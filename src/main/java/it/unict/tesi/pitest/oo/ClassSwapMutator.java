package it.unict.tesi.pitest.oo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.pitest.bytecode.ASMVersion;
import org.pitest.mutationtest.engine.MutationIdentifier;
import org.pitest.mutationtest.engine.gregor.MethodInfo;
import org.pitest.mutationtest.engine.gregor.MethodMutatorFactory;
import org.pitest.mutationtest.engine.gregor.MutationContext;
import org.pitest.reloc.asm.MethodVisitor;
import org.pitest.reloc.asm.Opcodes;

/**
 * Operatore 1 della tesi: <b>sostituzione della classe istanziata</b>
 * ({@value #NAME}).
 *
 * <p>Dove il codice crea un oggetto con {@code new C(args)}, il mutante crea
 * invece un oggetto di una classe sorella S, compatibile con il tipo con cui
 * il codice usa l'oggetto e con un costruttore con gli stessi argomenti:
 * {@code new Blinky(sprite)} diventa {@code new Pinky(sprite)}. Il programma
 * resta valido, ma l'oggetto ha il comportamento di un'altra sottoclasse: una
 * suite di test se ne accorge solo se distingue i comportamenti delle classi
 * della gerarchia. Le regole di validita' sono in {@link SwapPlanner}.
 *
 * <p>Riferimento in letteratura: operatori PNC/CRT di MuJava (Ma, Offutt,
 * Kwon). Rispetto a PNC (che sostituisce il tipo con un figlio) qui si
 * sostituisce con una classe sorella, sul bytecode e dentro PITest.
 *
 * <p><b>Varianti.</b> Un sito {@code new} puo' avere piu' sorelle valide e
 * ognuna deve diventare un mutante distinto. PITest identifica un mutante con
 * (metodo, indice dell'istruzione, id dell'operatore): per questo l'operatore
 * esiste in {@value #VARIANTS} varianti, e la variante k produce lo scambio con
 * la k-esima sorella valida in ordine alfabetico. Tutte le varianti hanno lo
 * stesso nome e si attivano insieme con {@code <mutator>OO_CLASS_SWAP</mutator>}
 * (stesso schema dell'operatore REMOVE_SWITCH di PITest).
 */
public final class ClassSwapMutator implements MethodMutatorFactory {

  public static final String NAME = "OO_CLASS_SWAP";
  static final int VARIANTS = 16;

  private final int variant;

  /** Usato dal ServiceLoader di PITest: corrisponde alla variante 0. */
  public ClassSwapMutator() {
    this(0);
  }

  ClassSwapMutator(int variant) {
    this.variant = variant;
  }

  static List<MethodMutatorFactory> allVariants() {
    List<MethodMutatorFactory> all = new ArrayList<>();
    for (int i = 0; i < VARIANTS; i++) {
      all.add(new ClassSwapMutator(i));
    }
    return all;
  }

  @Override
  public MethodVisitor create(MutationContext context, MethodInfo methodInfo,
      MethodVisitor methodVisitor) {
    List<List<String>> plan = SwapPlanner.forClass(context.getClassInfo().getName())
        .sitesOf(methodInfo.getName(), methodInfo.getMethodDescriptor());
    if (plan.isEmpty()) {
      return null; // nessuna new sostituibile in questo metodo
    }
    return new SwapVisitor(context, plan, methodVisitor);
  }

  @Override
  public String getGloballyUniqueId() {
    return getClass().getName() + "_" + variant;
  }

  @Override
  public String getName() {
    return NAME;
  }

  @Override
  public String toString() {
    return NAME + "_" + variant;
  }

  /** Legge il metodo in streaming e applica lo scambio previsto dal piano. */
  private final class SwapVisitor extends MethodVisitor {

    private final MutationContext context;
    private final List<List<String>> plan;
    /** new in attesa del costruttore: {tipo originale, tipo emesso}. */
    private final Deque<String[]> pending = new ArrayDeque<>();
    private int newOrdinal = -1;

    SwapVisitor(MutationContext context, List<List<String>> plan, MethodVisitor next) {
      super(ASMVersion.ASM_VERSION, next);
      this.context = context;
      this.plan = plan;
    }

    @Override
    public void visitTypeInsn(int opcode, String type) {
      if (opcode != Opcodes.NEW) {
        super.visitTypeInsn(opcode, type);
        return;
      }
      newOrdinal++;
      String emitted = type;
      if (newOrdinal < plan.size() && plan.get(newOrdinal).size() > variant) {
        String sibling = plan.get(newOrdinal).get(variant);
        MutationIdentifier id = context.registerMutation(ClassSwapMutator.this,
            "OO_CLASS_SWAP: replaced instantiation of " + SutIndex.simpleName(type)
                + " with " + SutIndex.simpleName(sibling));
        if (context.shouldMutate(id)) {
          emitted = sibling;
        }
      }
      pending.push(new String[] {type, emitted});
      super.visitTypeInsn(opcode, emitted);
    }

    @Override
    public void visitMethodInsn(int opcode, String owner, String name, String descriptor,
        boolean isInterface) {
      String actualOwner = owner;
      if (opcode == Opcodes.INVOKESPECIAL && "<init>".equals(name)
          && !pending.isEmpty() && pending.peek()[0].equals(owner)) {
        actualOwner = pending.pop()[1];
      }
      super.visitMethodInsn(opcode, actualOwner, name, descriptor, isInterface);
    }
  }
}
