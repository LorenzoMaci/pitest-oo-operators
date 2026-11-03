package it.unict.tesi.pitest.oo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.pitest.reloc.asm.ClassReader;
import org.pitest.reloc.asm.Handle;
import org.pitest.reloc.asm.MethodVisitor;
import org.pitest.reloc.asm.Opcodes;
import org.pitest.reloc.asm.Type;
import org.pitest.reloc.asm.tree.AbstractInsnNode;
import org.pitest.reloc.asm.tree.ClassNode;
import org.pitest.reloc.asm.tree.FieldInsnNode;
import org.pitest.reloc.asm.tree.FrameNode;
import org.pitest.reloc.asm.tree.IincInsnNode;
import org.pitest.reloc.asm.tree.InsnList;
import org.pitest.reloc.asm.tree.InsnNode;
import org.pitest.reloc.asm.tree.IntInsnNode;
import org.pitest.reloc.asm.tree.InvokeDynamicInsnNode;
import org.pitest.reloc.asm.tree.JumpInsnNode;
import org.pitest.reloc.asm.tree.LabelNode;
import org.pitest.reloc.asm.tree.LdcInsnNode;
import org.pitest.reloc.asm.tree.LineNumberNode;
import org.pitest.reloc.asm.tree.LookupSwitchInsnNode;
import org.pitest.reloc.asm.tree.MethodInsnNode;
import org.pitest.reloc.asm.tree.MethodNode;
import org.pitest.reloc.asm.tree.MultiANewArrayInsnNode;
import org.pitest.reloc.asm.tree.TableSwitchInsnNode;
import org.pitest.reloc.asm.tree.TryCatchBlockNode;
import org.pitest.reloc.asm.tree.TypeInsnNode;
import org.pitest.reloc.asm.tree.VarInsnNode;

/**
 * Per ogni classe del SUT calcola, metodo per metodo, i "donatori" validi
 * dell'operatore {@link SiblingDispatchMutator}.
 *
 * <p>Sia C una classe del SUT con padre diretto P (del SUT, diverso da Object)
 * e sia m un metodo di C che <b>ridefinisce</b> un metodo ereditato da P o da
 * un suo antenato (tipicamente un metodo astratto, come
 * {@code Ghost.nextAiMove()} in JPacman). Una classe S e' un donatore di C.m se:
 * <ol>
 *   <li>S e' una <b>sorella</b> di C: stesso padre diretto P;</li>
 *   <li>S ha una propria implementazione di m (stesso nome e descrittore);</li>
 *   <li>il corpo di S.m e' <b>trapiantabile</b> in C: usa solo cio' che C
 *       possiede a sua volta, cioe' i membri ereditati da P e dai suoi antenati,
 *       le proprie variabili locali e classi/membri accessibili da C. Non deve
 *       usare campi o metodi dichiarati in S stessa (ne' privati ne' no), ne'
 *       produrre valori di tipo S diversi da {@code this};</li>
 *   <li>il corpo di S.m non e' "banale", cioe' non si limita a restituire un
 *       valore di default ({@code null}, 0, {@code false}, {@code Optional.empty()}...):
 *       quel mutante coinciderebbe con un operatore standard di PITest
 *       (EMPTY_RETURNS, NULL_RETURNS...);</li>
 *   <li>il corpo trapiantato e' diverso da quello che C ha gia' (altrimenti il
 *       mutante sarebbe equivalente per costruzione).</li>
 * </ol>
 *
 * <p>Nel corpo trapiantato i riferimenti a membri ereditati scritti con
 * proprietario S (javac scrive {@code getSquare()} come
 * {@code invokevirtual S.getSquare}) vengono riscritti con proprietario C. La
 * regola 3 garantisce che questo sia corretto: l'unico valore di tipo S nel
 * corpo e' {@code this}, che nel mutante e' un C.
 *
 * <p>Il campo sintetico {@code $assertionsDisabled}, generato da javac per le
 * {@code assert}, viene preso da C se C lo possiede; altrimenti le asserzioni
 * del donatore vengono saltate (sostituito con la costante {@code true}).
 */
final class DispatchPlanner {

  static final String ASSERTIONS_FIELD = "$assertionsDisabled";
  private static final String OBJECT = "java/lang/Object";

  private static final Map<String, DispatchPlanner> CACHE = new HashMap<>();
  private static final Map<String, Optional<ClassNode>> NODES = new HashMap<>();

  /** Un corpo pronto da trapiantare in C.m al posto dell'originale. */
  static final class Donor {
    final String donorClass;
    private final InsnList template;
    private final List<TryCatchBlockNode> tryCatch;
    final int maxStack;
    final int maxLocals;

    Donor(String donorClass, InsnList template, List<TryCatchBlockNode> tryCatch,
        int maxStack, int maxLocals) {
      this.donorClass = donorClass;
      this.template = template;
      this.tryCatch = tryCatch;
      this.maxStack = maxStack;
      this.maxLocals = maxLocals;
    }

    /**
     * Emette il corpo trapiantato verso {@code mv}. Ogni chiamata usa etichette
     * nuove: lo stesso modello puo' essere emesso piu' volte (un ClassWriter
     * diverso per ogni mutante).
     */
    void emit(MethodVisitor mv) {
      Map<LabelNode, LabelNode> labels = new HashMap<>();
      for (AbstractInsnNode i = template.getFirst(); i != null; i = i.getNext()) {
        if (i instanceof LabelNode) {
          labels.put((LabelNode) i, new LabelNode());
        }
      }
      for (TryCatchBlockNode t : tryCatch) {
        new TryCatchBlockNode(labels.get(t.start), labels.get(t.end),
            labels.get(t.handler), t.type).accept(mv);
      }
      InsnList copy = new InsnList();
      for (AbstractInsnNode i = template.getFirst(); i != null; i = i.getNext()) {
        copy.add(i.clone(labels));
      }
      copy.accept(mv);
    }
  }

  /** chiave del metodo (nome + descrittore) -> donatori in ordine alfabetico. */
  private final Map<String, List<Donor>> plans = new HashMap<>();
  /** chiave del metodo -> istruzione a cui ancorare il mutante (vedi {@link #anchorOf}). */
  private final Map<String, Integer> anchors = new HashMap<>();

  private DispatchPlanner(SutIndex index, String c) {
    SutIndex.ClassFacts cf = index.facts(c);
    Optional<ClassNode> cn = node(index, c);
    if (cf == null || !cn.isPresent() || cf.superName == null
        || OBJECT.equals(cf.superName) || !index.contains(cf.superName)) {
      return;
    }
    String parent = cf.superName;
    for (MethodNode m : cn.get().methods) {
      if (!isReceiver(index, parent, m)) {
        continue;
      }
      String key = m.name + m.desc;
      List<Donor> donors = new ArrayList<>();
      for (String s : index.directSubclassesOf(parent)) {
        if (s.equals(c)) {
          continue;
        }
        node(index, s).flatMap(sn -> findConcrete(sn, key))
            .flatMap(sm -> transplant(index, c, s, sm))
            .filter(d -> !fingerprint(d.template).equals(fingerprint(m.instructions)))
            .ifPresent(donors::add);
      }
      int anchor = anchor(m);
      if (!donors.isEmpty() && anchor >= 0) {
        plans.put(key, donors);
        anchors.put(key, anchor);
      }
    }
  }

  static synchronized DispatchPlanner forClass(String className) {
    SutIndex index = SutIndex.get();
    String key = SutIndex.configuredRoots() + "|" + className;
    return CACHE.computeIfAbsent(key, k -> new DispatchPlanner(index, className));
  }

  /** I donatori del metodo: lista vuota se non ce ne sono. */
  List<Donor> donorsOf(String methodName, String methodDesc) {
    return plans.getOrDefault(methodName + methodDesc, Collections.emptyList());
  }

  /**
   * Posizione (contando solo le istruzioni vere, senza etichette, righe e
   * frame) della prima istruzione di C.m che non appartiene alle
   * {@code assert} iniziali del metodo. Il mutante viene registrato li':
   * PITest scarta di proposito i mutanti che cadono dentro un'asserzione
   * (filtro standard), e in JPacman tutti i {@code nextAiMove} iniziano con
   * {@code assert hasSquare()}. -1 se il metodo e' fatto solo di asserzioni.
   */
  int anchorOf(String methodName, String methodDesc) {
    return anchors.getOrDefault(methodName + methodDesc, -1);
  }

  static int anchor(MethodNode m) {
    int ordinal = 0;
    AbstractInsnNode i = m.instructions.getFirst();
    while (i != null) {
      if (i.getOpcode() < 0) {
        i = i.getNext();
        continue;
      }
      AbstractInsnNode next = nextReal(i);
      boolean assertStart = i instanceof FieldInsnNode
          && ASSERTIONS_FIELD.equals(((FieldInsnNode) i).name)
          && next instanceof JumpInsnNode && next.getOpcode() == Opcodes.IFNE;
      if (!assertStart) {
        return ordinal;
      }
      // salta fino all'etichetta di fine asserzione, contando le istruzioni
      LabelNode end = ((JumpInsnNode) next).label;
      while (i != null && i != end) {
        if (i.getOpcode() >= 0) {
          ordinal++;
        }
        i = i.getNext();
      }
    }
    return -1;
  }

  private static AbstractInsnNode nextReal(AbstractInsnNode i) {
    AbstractInsnNode n = i.getNext();
    while (n != null && n.getOpcode() < 0) {
      n = n.getNext();
    }
    return n;
  }

  // ---------------------------------------------------------- chi puo' ricevere

  private static boolean isReceiver(SutIndex index, String parent, MethodNode m) {
    int excluded = Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE
        | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE | Opcodes.ACC_PRIVATE;
    if ((m.access & excluded) != 0 || m.name.startsWith("<") || m.instructions.size() == 0) {
      return false;
    }
    // deve ridefinire un metodo ereditato (dispatch polimorfico)
    SutIndex.ClassFacts decl = index.declaringMethod(parent, m.name + m.desc);
    if (decl == null) {
      return false;
    }
    int acc = decl.methods.get(m.name + m.desc);
    return (acc & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) == 0;
  }

  private static Optional<MethodNode> findConcrete(ClassNode sn, String key) {
    int excluded = Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE
        | Opcodes.ACC_SYNTHETIC | Opcodes.ACC_BRIDGE;
    return sn.methods.stream()
        .filter(m -> (m.name + m.desc).equals(key) && (m.access & excluded) == 0)
        .findFirst();
  }

  // ------------------------------------------------------------- trapianto

  /**
   * Copia il corpo di S.m adattandolo a C, oppure {@code Optional.empty()} se
   * il trapianto non e' possibile (regole 3-4 della documentazione di classe).
   */
  private static Optional<Donor> transplant(SutIndex index, String c, String s, MethodNode sm) {
    Map<LabelNode, LabelNode> labels = new HashMap<>();
    for (AbstractInsnNode i = sm.instructions.getFirst(); i != null; i = i.getNext()) {
      if (i instanceof LabelNode) {
        labels.put((LabelNode) i, new LabelNode());
      }
    }
    boolean cHasAssertions = index.facts(c).fields.containsKey(ASSERTIONS_FIELD);
    InsnList out = new InsnList();
    for (AbstractInsnNode i = sm.instructions.getFirst(); i != null; i = i.getNext()) {
      if (i instanceof LineNumberNode || i instanceof FrameNode) {
        continue; // le righe sono del donatore; i frame li ricalcola PITest
      }
      AbstractInsnNode copy = i.clone(labels);
      if (copy instanceof FieldInsnNode) {
        FieldInsnNode f = (FieldInsnNode) copy;
        if (f.getOpcode() == Opcodes.GETSTATIC && f.owner.equals(s)
            && ASSERTIONS_FIELD.equals(f.name)) {
          if (cHasAssertions) {
            f.owner = c;
          } else {
            copy = new InsnNode(Opcodes.ICONST_1); // asserzioni del donatore saltate
          }
        } else if (!adaptField(index, c, s, f)) {
          return Optional.empty();
        }
      } else if (copy instanceof MethodInsnNode) {
        if (!adaptMethod(index, c, s, (MethodInsnNode) copy)) {
          return Optional.empty();
        }
      } else if (!checkOther(index, c, s, copy)) {
        return Optional.empty();
      }
      out.add(copy);
    }
    if (isTrivial(out)) {
      return Optional.empty();
    }
    List<TryCatchBlockNode> tcb = new ArrayList<>();
    for (TryCatchBlockNode t : sm.tryCatchBlocks) {
      if (t.type != null && !classAccessible(index, c, t.type)) {
        return Optional.empty();
      }
      tcb.add(new TryCatchBlockNode(labels.get(t.start), labels.get(t.end),
          labels.get(t.handler), t.type));
    }
    return Optional.of(new Donor(s, out, tcb, sm.maxStack, sm.maxLocals));
  }

  private static boolean adaptField(SutIndex index, String c, String s, FieldInsnNode f) {
    if (mentions(f.desc, s)) {
      return false; // produrrebbe un valore di tipo S diverso da this
    }
    boolean isStatic = f.getOpcode() == Opcodes.GETSTATIC || f.getOpcode() == Opcodes.PUTSTATIC;
    if (!index.contains(f.owner)) {
      return true; // campo del JDK o di una libreria: invariato
    }
    SutIndex.ClassFacts decl = index.declaringField(f.owner, f.name);
    if (decl == null) {
      return false; // non risolvibile nel SUT: scelta prudente
    }
    if (f.owner.equals(s)) {
      if (decl.name.equals(s)) {
        // campo proprio di S: un'istanza di C non lo possiede
        if (!isStatic) {
          return false;
        }
      } else if (!isStatic) {
        f.owner = c; // campo d'istanza ereditato da un antenato comune
      }
    }
    return classAccessible(index, c, f.owner)
        && memberAccessible(index, c, decl, decl.fields.get(f.name));
  }

  private static boolean adaptMethod(SutIndex index, String c, String s, MethodInsnNode mi) {
    if (Type.getReturnType(mi.desc).getSort() == Type.OBJECT
        && Type.getReturnType(mi.desc).getInternalName().equals(s)) {
      return false; // restituirebbe un valore di tipo S
    }
    if (!index.contains(mi.owner)) {
      return true; // metodo del JDK o di una libreria: invariato
    }
    String key = mi.name + mi.desc;
    if (mi.owner.equals(s)) {
      if (mi.getOpcode() == Opcodes.INVOKESPECIAL) {
        return false; // costruttore o metodo privato di S
      }
      SutIndex.ClassFacts decl = index.declaringMethod(s, key);
      if (decl != null && decl.name.equals(s)) {
        return false; // metodo proprio di S
      }
      if (mi.getOpcode() == Opcodes.INVOKESTATIC) {
        return decl != null && memberAccessible(index, c, decl, decl.methods.get(key));
      }
      if (decl == null && !sameInterfaces(index, c, s)) {
        return false; // potrebbe essere un default di un'interfaccia che C non ha
      }
      mi.owner = c;
      return decl == null || memberAccessible(index, c, decl, decl.methods.get(key));
    }
    if (mi.name.equals("<init>")) {
      SutIndex.ClassFacts f = index.facts(mi.owner);
      Integer acc = f == null ? null : f.constructors.get(mi.desc);
      return acc != null && classAccessible(index, c, mi.owner)
          && memberAccessible(index, c, f, acc);
    }
    SutIndex.ClassFacts decl = index.declaringMethod(mi.owner, key);
    return classAccessible(index, c, mi.owner)
        && (decl == null || memberAccessible(index, c, decl, decl.methods.get(key)));
  }

  /** Istruzioni diverse da campi e metodi: niente valori di tipo S, tipi accessibili. */
  private static boolean checkOther(SutIndex index, String c, String s, AbstractInsnNode i) {
    if (i instanceof VarInsnNode) {
      VarInsnNode v = (VarInsnNode) i;
      return !(v.var == 0 && v.getOpcode() == Opcodes.ASTORE); // this non va riassegnato
    }
    if (i instanceof TypeInsnNode) {
      TypeInsnNode t = (TypeInsnNode) i;
      if (t.desc.equals(s) && t.getOpcode() != Opcodes.INSTANCEOF) {
        return false; // NEW S, CHECKCAST S, ANEWARRAY S
      }
      Type ref = t.desc.startsWith("[") ? Type.getType(t.desc).getElementType()
          : Type.getObjectType(t.desc);
      return ref.getSort() != Type.OBJECT || classAccessible(index, c, ref.getInternalName());
    }
    if (i instanceof LdcInsnNode && ((LdcInsnNode) i).cst instanceof Type) {
      Type t = (Type) ((LdcInsnNode) i).cst;
      return t.getSort() != Type.OBJECT || classAccessible(index, c, t.getInternalName());
    }
    if (i instanceof MultiANewArrayInsnNode) {
      return !mentions(((MultiANewArrayInsnNode) i).desc, s);
    }
    if (i instanceof InvokeDynamicInsnNode) {
      InvokeDynamicInsnNode d = (InvokeDynamicInsnNode) i;
      if (mentions(d.desc, s) || d.bsm.getOwner().equals(s)) {
        return false; // per esempio una lambda che cattura this come S
      }
      for (Object a : d.bsmArgs) {
        if (a instanceof Handle && ((Handle) a).getOwner().equals(s)) {
          return false; // riferimento a un metodo (o a una lambda) di S
        }
      }
    }
    return true;
  }

  private static boolean mentions(String desc, String s) {
    return desc.contains("L" + s + ";");
  }

  private static boolean sameInterfaces(SutIndex index, String c, String s) {
    return index.facts(c).interfaces.containsAll(index.facts(s).interfaces);
  }

  /** Classi del SUT: pubbliche oppure dello stesso pacchetto di C. */
  private static boolean classAccessible(SutIndex index, String c, String type) {
    SutIndex.ClassFacts f = index.facts(type);
    return f == null || (f.access & Opcodes.ACC_PUBLIC) != 0
        || SutIndex.packageOf(type).equals(SutIndex.packageOf(c));
  }

  private static boolean memberAccessible(SutIndex index, String c,
      SutIndex.ClassFacts decl, int access) {
    if ((access & Opcodes.ACC_PUBLIC) != 0) {
      return true;
    }
    if ((access & Opcodes.ACC_PRIVATE) != 0) {
      return decl.name.equals(c);
    }
    boolean samePackage = SutIndex.packageOf(decl.name).equals(SutIndex.packageOf(c));
    if ((access & Opcodes.ACC_PROTECTED) != 0) {
      return samePackage || index.isSubtype(c, decl.name);
    }
    return samePackage; // visibilita' di pacchetto
  }

  // ------------------------------------------------------- corpi "banali"

  /**
   * Vero se il corpo restituisce soltanto un valore di default: e' cio' che
   * fanno gia' gli operatori standard di PITest sui valori di ritorno.
   */
  static boolean isTrivial(InsnList body) {
    List<AbstractInsnNode> real = new ArrayList<>();
    for (AbstractInsnNode i = body.getFirst(); i != null; i = i.getNext()) {
      if (i.getOpcode() >= 0) {
        real.add(i);
      }
    }
    if (real.size() == 1) {
      return real.get(0).getOpcode() == Opcodes.RETURN;
    }
    if (real.size() != 2) {
      return false;
    }
    int ret = real.get(1).getOpcode();
    if (ret < Opcodes.IRETURN || ret > Opcodes.ARETURN) {
      return false;
    }
    AbstractInsnNode v = real.get(0);
    switch (v.getOpcode()) {
      case Opcodes.ACONST_NULL:
      case Opcodes.ICONST_0:
      case Opcodes.ICONST_1:
      case Opcodes.LCONST_0:
      case Opcodes.FCONST_0:
      case Opcodes.DCONST_0:
        return true;
      case Opcodes.LDC:
        return "".equals(((LdcInsnNode) v).cst);
      case Opcodes.INVOKESTATIC:
        MethodInsnNode mi = (MethodInsnNode) v;
        return mi.desc.startsWith("()")
            && (("java/util/Optional".equals(mi.owner) && "empty".equals(mi.name))
            || ("java/util/Collections".equals(mi.owner) && mi.name.startsWith("empty")));
      default:
        return false;
    }
  }

  // ------------------------------------------------------- confronto di corpi

  /** Descrizione testuale delle istruzioni, per riconoscere corpi identici. */
  static String fingerprint(InsnList body) {
    Map<LabelNode, Integer> ids = new HashMap<>();
    StringBuilder sb = new StringBuilder();
    for (AbstractInsnNode i = body.getFirst(); i != null; i = i.getNext()) {
      if (i instanceof LineNumberNode || i instanceof FrameNode) {
        continue;
      }
      sb.append(i.getOpcode()).append(' ');
      if (i instanceof LabelNode) {
        sb.append('L').append(ids.computeIfAbsent((LabelNode) i, k -> ids.size()));
      } else if (i instanceof JumpInsnNode) {
        sb.append('L').append(ids.computeIfAbsent(((JumpInsnNode) i).label, k -> ids.size()));
      } else if (i instanceof IntInsnNode) {
        sb.append(((IntInsnNode) i).operand);
      } else if (i instanceof VarInsnNode) {
        sb.append(((VarInsnNode) i).var);
      } else if (i instanceof IincInsnNode) {
        sb.append(((IincInsnNode) i).var).append(',').append(((IincInsnNode) i).incr);
      } else if (i instanceof TypeInsnNode) {
        sb.append(((TypeInsnNode) i).desc);
      } else if (i instanceof FieldInsnNode) {
        FieldInsnNode f = (FieldInsnNode) i;
        sb.append(f.owner).append('.').append(f.name).append(f.desc);
      } else if (i instanceof MethodInsnNode) {
        MethodInsnNode m = (MethodInsnNode) i;
        sb.append(m.owner).append('.').append(m.name).append(m.desc);
      } else if (i instanceof InvokeDynamicInsnNode) {
        InvokeDynamicInsnNode d = (InvokeDynamicInsnNode) i;
        sb.append(d.name).append(d.desc).append(java.util.Arrays.toString(d.bsmArgs));
      } else if (i instanceof LdcInsnNode) {
        sb.append(((LdcInsnNode) i).cst);
      } else if (i instanceof TableSwitchInsnNode) {
        TableSwitchInsnNode t = (TableSwitchInsnNode) i;
        sb.append(t.min).append("..").append(t.max).append(" L")
            .append(ids.computeIfAbsent(t.dflt, k -> ids.size()));
        t.labels.forEach(l -> sb.append(" L").append(ids.computeIfAbsent(l, k -> ids.size())));
      } else if (i instanceof LookupSwitchInsnNode) {
        LookupSwitchInsnNode t = (LookupSwitchInsnNode) i;
        sb.append(t.keys).append(" L").append(ids.computeIfAbsent(t.dflt, k -> ids.size()));
        t.labels.forEach(l -> sb.append(" L").append(ids.computeIfAbsent(l, k -> ids.size())));
      } else if (i instanceof MultiANewArrayInsnNode) {
        sb.append(((MultiANewArrayInsnNode) i).desc);
      }
      sb.append('\n');
    }
    return sb.toString();
  }

  // ------------------------------------------------------------ lettura classi

  private static synchronized Optional<ClassNode> node(SutIndex index, String name) {
    String key = SutIndex.configuredRoots() + "|" + name;
    return NODES.computeIfAbsent(key, k -> index.bytes(name).map(b -> {
      ClassNode cn = new ClassNode();
      new ClassReader(b).accept(cn, 0);
      return cn;
    }));
  }
}
