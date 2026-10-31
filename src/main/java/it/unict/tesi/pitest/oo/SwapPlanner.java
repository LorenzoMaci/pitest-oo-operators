package it.unict.tesi.pitest.oo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.pitest.reloc.asm.ClassReader;
import org.pitest.reloc.asm.Opcodes;
import org.pitest.reloc.asm.Type;
import org.pitest.reloc.asm.tree.AbstractInsnNode;
import org.pitest.reloc.asm.tree.ClassNode;
import org.pitest.reloc.asm.tree.FieldInsnNode;
import org.pitest.reloc.asm.tree.LocalVariableNode;
import org.pitest.reloc.asm.tree.MethodInsnNode;
import org.pitest.reloc.asm.tree.MethodNode;
import org.pitest.reloc.asm.tree.TypeInsnNode;
import org.pitest.reloc.asm.tree.VarInsnNode;

/**
 * Per ogni classe del SUT calcola, metodo per metodo, le sostituzioni valide
 * per ciascuna istruzione {@code new}.
 *
 * <p>Uno "scambio" {@code new C(args)} -> {@code new S(args)} e' valido se:
 * <ol>
 *   <li>C e' una classe del SUT e S e' una sua sorella ({@link SutIndex#siblingsOf});</li>
 *   <li>S ha un costruttore con lo stesso descrittore di quello usato per C ed
 *       e' istanziabile dalla classe mutata;</li>
 *   <li>il nuovo oggetto finisce subito in un "contenitore" di cui si conosce il
 *       tipo dichiarato T, e S e' sottotipo di T. I contenitori riconosciuti sono:
 *       {@code return} (tipo di ritorno del metodo), assegnazione a un campo
 *       (tipo del campo), assegnazione a una variabile locale (tipo dichiarato
 *       nella tabella delle variabili locali), ultimo argomento di una chiamata
 *       (tipo del parametro).</li>
 * </ol>
 * La regola 3 garantisce che il bytecode mutato sia valido: il codice dopo la
 * {@code new} vede l'oggetto solo attraverso il tipo T, che S rispetta. In
 * qualunque altro caso (per esempio {@code new C().metodoSoloDiC()}) lo scambio
 * viene scartato: e' una scelta conservativa, che preferisce perdere qualche
 * mutante piuttosto che generarne di non validi.
 *
 * <p>Le istruzioni {@code new} sono numerate in ordine di comparsa nel metodo
 * (ordinale): il mutatore, che legge il metodo in streaming, usa lo stesso
 * ordinale per ritrovare il piano.
 */
final class SwapPlanner {

  private static final Map<String, SwapPlanner> CACHE = new HashMap<>();

  /** chiave del metodo (nome + descrittore) -> per ogni new, le sorelle valide. */
  private final Map<String, List<List<String>>> plans = new HashMap<>();

  private SwapPlanner(SutIndex index, String className) {
    index.bytes(className).ifPresent(bytes -> {
      ClassNode cn = new ClassNode();
      new ClassReader(bytes).accept(cn, 0);
      for (MethodNode m : cn.methods) {
        List<List<String>> sites = planMethod(index, className, m);
        if (sites.stream().anyMatch(s -> !s.isEmpty())) {
          plans.put(m.name + m.desc, sites);
        }
      }
    });
  }

  static synchronized SwapPlanner forClass(String className) {
    SutIndex index = SutIndex.get();
    String key = SutIndex.configuredRoots() + "|" + className;
    return CACHE.computeIfAbsent(key, k -> new SwapPlanner(index, className));
  }

  /** Il piano del metodo: lista vuota se non ha scambi possibili. */
  List<List<String>> sitesOf(String methodName, String methodDesc) {
    return plans.getOrDefault(methodName + methodDesc, Collections.emptyList());
  }

  // ------------------------------------------------------------------ analisi

  private static List<List<String>> planMethod(SutIndex index, String owner, MethodNode m) {
    List<List<String>> sites = new ArrayList<>();
    // pila delle new in attesa del loro costruttore: {ordinale, tipo}
    Deque<Object[]> pending = new ArrayDeque<>();
    for (AbstractInsnNode insn = m.instructions.getFirst(); insn != null; insn = insn.getNext()) {
      if (insn.getOpcode() == Opcodes.NEW) {
        pending.push(new Object[] {sites.size(), ((TypeInsnNode) insn).desc});
        sites.add(Collections.emptyList());
      } else if (insn.getOpcode() == Opcodes.INVOKESPECIAL
          && "<init>".equals(((MethodInsnNode) insn).name)
          && !pending.isEmpty()
          && pending.peek()[1].equals(((MethodInsnNode) insn).owner)) {
        Object[] site = pending.pop();
        int ordinal = (Integer) site[0];
        String created = (String) site[1];
        String ctorDesc = ((MethodInsnNode) insn).desc;
        String target = declaredTargetType(m, insn);
        if (target != null && index.contains(created) && index.isSubtype(created, target)) {
          List<String> valid = index.siblingsOf(created).stream()
              .filter(s -> index.canInstantiate(owner, s, ctorDesc))
              .filter(s -> index.isSubtype(s, target))
              .collect(Collectors.toList());
          sites.set(ordinal, valid);
        }
      }
    }
    return sites;
  }

  /**
   * Il tipo dichiarato del "contenitore" in cui finisce l'oggetto appena
   * costruito, oppure null se non e' riconoscibile.
   */
  private static String declaredTargetType(MethodNode m, AbstractInsnNode init) {
    AbstractInsnNode next = nextReal(init);
    if (next == null) {
      return null;
    }
    switch (next.getOpcode()) {
      case Opcodes.ARETURN:
        return objectType(Type.getReturnType(m.desc));
      case Opcodes.PUTFIELD:
      case Opcodes.PUTSTATIC:
        return objectType(Type.getType(((FieldInsnNode) next).desc));
      case Opcodes.ASTORE:
        return localVariableType(m, (VarInsnNode) next);
      case Opcodes.INVOKEVIRTUAL:
      case Opcodes.INVOKESPECIAL:
      case Opcodes.INVOKESTATIC:
      case Opcodes.INVOKEINTERFACE: {
        Type[] args = Type.getArgumentTypes(((MethodInsnNode) next).desc);
        return args.length == 0 ? null : objectType(args[args.length - 1]);
      }
      default:
        return null;
    }
  }

  /**
   * Tipo dichiarato della variabile locale assegnata, dalla tabella di debug.
   * Se la variabile viene dichiarata proprio con questa assegnazione, la sua
   * vita inizia subito dopo la store; altrimenti si cerca la variabile gia'
   * viva in quel punto con lo stesso indice.
   */
  private static String localVariableType(MethodNode m, VarInsnNode store) {
    if (m.localVariables == null) {
      return null;
    }
    int storeAt = m.instructions.indexOf(store);
    AbstractInsnNode after = nextReal(store);
    int nextAt = after == null ? m.instructions.size() : m.instructions.indexOf(after);
    LocalVariableNode declared = null;
    LocalVariableNode live = null;
    for (LocalVariableNode lv : m.localVariables) {
      if (lv.index != store.var) {
        continue;
      }
      int start = m.instructions.indexOf(lv.start);
      int end = m.instructions.indexOf(lv.end);
      if (start > storeAt && start <= nextAt) {
        declared = lv;
      } else if (start <= storeAt && storeAt < end) {
        live = lv;
      }
    }
    LocalVariableNode chosen = declared != null ? declared : live;
    return chosen == null ? null : objectType(Type.getType(chosen.desc));
  }

  private static String objectType(Type t) {
    return t.getSort() == Type.OBJECT ? t.getInternalName() : null;
  }

  private static AbstractInsnNode nextReal(AbstractInsnNode insn) {
    AbstractInsnNode n = insn.getNext();
    while (n != null && n.getOpcode() < 0) {
      n = n.getNext(); // salta etichette, numeri di riga e frame
    }
    return n;
  }
}
