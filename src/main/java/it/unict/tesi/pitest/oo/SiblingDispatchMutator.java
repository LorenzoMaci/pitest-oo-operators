package it.unict.tesi.pitest.oo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.pitest.bytecode.ASMVersion;
import org.pitest.mutationtest.engine.MutationIdentifier;
import org.pitest.mutationtest.engine.gregor.MethodInfo;
import org.pitest.mutationtest.engine.gregor.MethodMutatorFactory;
import org.pitest.mutationtest.engine.gregor.MutationContext;
import org.pitest.reloc.asm.AnnotationVisitor;
import org.pitest.reloc.asm.Handle;
import org.pitest.reloc.asm.Label;
import org.pitest.reloc.asm.MethodVisitor;
import org.pitest.reloc.asm.TypePath;

/**
 * Operatore 2 della tesi: <b>ridirezione del dispatch verso una classe
 * sorella</b> ({@value #NAME}).
 *
 * <p>Quando un metodo ridefinito viene invocato in modo polimorfico, la JVM
 * esegue l'implementazione della classe effettiva dell'oggetto. Il mutante fa
 * si' che, per gli oggetti di una classe C, venga eseguita invece
 * l'implementazione di una classe sorella S: in JPacman, per esempio, Pinky
 * "ragiona come Blinky" ({@code Pinky.nextAiMove()} esegue il corpo di
 * {@code Blinky.nextAiMove()}). Il resto dell'oggetto (campi, sprite, altri
 * metodi) resta quello di C. Una suite di test se ne accorge solo se verifica il
 * comportamento specifico di ciascuna sottoclasse, non soltanto che "un"
 * comportamento ci sia.
 *
 * <p><b>Perche' copiare il corpo.</b> Dal punto di chiamata non si puo'
 * invocare il metodo di S su un oggetto di tipo C: la JVM lo rifiuta. Per
 * questo il corpo di S.m viene copiato dentro C.m, adattando i riferimenti; le
 * regole che garantiscono che la copia sia valida sono in {@link DispatchPlanner}.
 *
 * <p>Riferimento in letteratura: gli operatori di ereditarieta' e polimorfismo
 * di MuJava (Ma, Offutt, Kwon), in particolare IOD (cancellazione del metodo
 * che ridefinisce: il figlio esegue il metodo del padre). Quando il metodo del
 * padre e' astratto, come in JPacman, IOD non e' applicabile; qui il figlio
 * esegue invece il metodo di una sorella.
 *
 * <p><b>Come avviene la sostituzione.</b> L'operatore registra il mutante
 * presso PITest alla prima istruzione che segue le eventuali {@code assert}
 * iniziali del metodo (PITest scarta i mutanti dentro le asserzioni; la riga di
 * ancoraggio e' anche quella che PITest usa per scegliere i test che coprono il
 * mutante). Se il mutante e' attivo, emette il corpo della sorella al posto di
 * quello originale; i dettagli sono in {@code TransplantVisitor}.
 *
 * <p><b>Varianti.</b> Come per {@link ClassSwapMutator}: la variante k usa la
 * k-esima sorella valida in ordine alfabetico; tutte si attivano insieme con
 * {@code <mutator>OO_SIBLING_DISPATCH</mutator>}.
 */
public final class SiblingDispatchMutator implements MethodMutatorFactory {

  public static final String NAME = "OO_SIBLING_DISPATCH";
  static final int VARIANTS = 16;

  private final int variant;

  /** Usato dal ServiceLoader di PITest: corrisponde alla variante 0. */
  public SiblingDispatchMutator() {
    this(0);
  }

  SiblingDispatchMutator(int variant) {
    this.variant = variant;
  }

  static List<MethodMutatorFactory> allVariants() {
    List<MethodMutatorFactory> all = new ArrayList<>();
    for (int i = 0; i < VARIANTS; i++) {
      all.add(new SiblingDispatchMutator(i));
    }
    return all;
  }

  @Override
  public MethodVisitor create(MutationContext context, MethodInfo methodInfo,
      MethodVisitor methodVisitor) {
    String owner = context.getClassInfo().getName();
    DispatchPlanner plan = DispatchPlanner.forClass(owner);
    List<DispatchPlanner.Donor> donors = plan.donorsOf(methodInfo.getName(),
        methodInfo.getMethodDescriptor());
    if (donors.size() <= variant) {
      return null; // nessuna sorella per questa variante
    }
    String description = NAME + ": " + SutIndex.simpleName(owner) + "."
        + methodInfo.getName() + " now runs the implementation of "
        + SutIndex.simpleName(donors.get(variant).donorClass);
    return new TransplantVisitor(context, donors.get(variant), description,
        plan.anchorOf(methodInfo.getName(), methodInfo.getMethodDescriptor()), methodVisitor);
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

  /**
   * Lascia scorrere il metodo originale, trattenendo solo il suo "prologo":
   * gli eventi dall'inizio del corpo fino all'istruzione di ancoraggio.
   * All'ancoraggio registra il mutante presso PITest:
   * <ul>
   *   <li>se il mutante non e' attivo, riemette il prologo e da li' in poi
   *       inoltra tutto senza ritardi;</li>
   *   <li>se e' attivo, scarta il prologo, emette il corpo del donatore e
   *       scarta il resto del corpo originale (istruzioni, etichette, righe,
   *       variabili locali, blocchi try/catch).</li>
   * </ul>
   * Il prologo e' conservato come elenco di chiamate, con gli oggetti
   * originali (etichette comprese), e non viene trattenuto altro: le varianti
   * successive della catena di PITest ricevono ogni istruzione nel momento in
   * cui PITest la sta leggendo, e quindi registrano i loro mutanti con lo
   * stesso indice d'istruzione sia nella fase di ricerca sia in quella di
   * generazione del mutante.
   */
  private final class TransplantVisitor extends MethodVisitor {

    private final MutationContext context;
    private final DispatchPlanner.Donor donor;
    private final String description;
    private final int anchor;
    private final List<Consumer<MethodVisitor>> prologue = new ArrayList<>();
    private boolean collecting;
    private boolean replaced;
    private int seen = -1;

    TransplantVisitor(MutationContext context, DispatchPlanner.Donor donor,
        String description, int anchor, MethodVisitor next) {
      super(ASMVersion.ASM_VERSION, next);
      this.context = context;
      this.donor = donor;
      this.description = description;
      this.anchor = anchor;
    }

    @Override
    public void visitCode() {
      super.visitCode();
      collecting = true;
    }

    /** Un'istruzione vera: conta e, all'ancoraggio, decide. */
    private void instruction(Consumer<MethodVisitor> event) {
      seen++;
      if (collecting && seen >= anchor) {
        collecting = false;
        MutationIdentifier id = context.registerMutation(SiblingDispatchMutator.this,
            description);
        replaced = context.shouldMutate(id);
        if (replaced) {
          prologue.clear();
          if (mv != null) {
            donor.emit(mv);
          }
        } else {
          flushPrologue();
        }
      }
      other(event);
    }

    /** Qualunque altro evento del corpo. */
    private void other(Consumer<MethodVisitor> event) {
      if (replaced) {
        return; // corpo originale scartato
      }
      if (collecting) {
        prologue.add(event);
      } else if (mv != null) {
        event.accept(mv);
      }
    }

    private void flushPrologue() {
      if (mv != null) {
        prologue.forEach(e -> e.accept(mv));
      }
      prologue.clear();
    }

    // ---- istruzioni

    @Override
    public void visitInsn(int opcode) {
      instruction(v -> v.visitInsn(opcode));
    }

    @Override
    public void visitIntInsn(int opcode, int operand) {
      instruction(v -> v.visitIntInsn(opcode, operand));
    }

    @Override
    public void visitVarInsn(int opcode, int var) {
      instruction(v -> v.visitVarInsn(opcode, var));
    }

    @Override
    public void visitTypeInsn(int opcode, String type) {
      instruction(v -> v.visitTypeInsn(opcode, type));
    }

    @Override
    public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
      instruction(v -> v.visitFieldInsn(opcode, owner, name, descriptor));
    }

    @Override
    public void visitMethodInsn(int opcode, String owner, String name, String descriptor,
        boolean isInterface) {
      instruction(v -> v.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
    }

    @Override
    public void visitInvokeDynamicInsn(String name, String descriptor, Handle bsm,
        Object... bsmArgs) {
      instruction(v -> v.visitInvokeDynamicInsn(name, descriptor, bsm, bsmArgs));
    }

    @Override
    public void visitJumpInsn(int opcode, Label label) {
      instruction(v -> v.visitJumpInsn(opcode, label));
    }

    @Override
    public void visitLdcInsn(Object value) {
      instruction(v -> v.visitLdcInsn(value));
    }

    @Override
    public void visitIincInsn(int var, int increment) {
      instruction(v -> v.visitIincInsn(var, increment));
    }

    @Override
    public void visitTableSwitchInsn(int min, int max, Label dflt, Label... labels) {
      instruction(v -> v.visitTableSwitchInsn(min, max, dflt, labels));
    }

    @Override
    public void visitLookupSwitchInsn(Label dflt, int[] keys, Label[] labels) {
      instruction(v -> v.visitLookupSwitchInsn(dflt, keys, labels));
    }

    @Override
    public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
      instruction(v -> v.visitMultiANewArrayInsn(descriptor, numDimensions));
    }

    // ---- altri elementi del corpo

    @Override
    public void visitLabel(Label label) {
      other(v -> v.visitLabel(label));
    }

    @Override
    public void visitLineNumber(int line, Label start) {
      other(v -> v.visitLineNumber(line, start));
    }

    @Override
    public void visitFrame(int type, int numLocal, Object[] local, int numStack,
        Object[] stack) {
      other(v -> v.visitFrame(type, numLocal, local, numStack, stack));
    }

    @Override
    public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
      other(v -> v.visitTryCatchBlock(start, end, handler, type));
    }

    @Override
    public void visitLocalVariable(String name, String descriptor, String signature,
        Label start, Label end, int index) {
      other(v -> v.visitLocalVariable(name, descriptor, signature, start, end, index));
    }

    @Override
    public AnnotationVisitor visitInsnAnnotation(int typeRef, TypePath typePath,
        String descriptor, boolean visible) {
      // annotazioni di tipo sulle istruzioni: non servono all'esecuzione
      return replaced || collecting ? null
          : super.visitInsnAnnotation(typeRef, typePath, descriptor, visible);
    }

    @Override
    public AnnotationVisitor visitTryCatchAnnotation(int typeRef, TypePath typePath,
        String descriptor, boolean visible) {
      return replaced || collecting ? null
          : super.visitTryCatchAnnotation(typeRef, typePath, descriptor, visible);
    }

    @Override
    public AnnotationVisitor visitLocalVariableAnnotation(int typeRef, TypePath typePath,
        Label[] start, Label[] end, int[] index, String descriptor, boolean visible) {
      return replaced || collecting ? null : super.visitLocalVariableAnnotation(typeRef,
          typePath, start, end, index, descriptor, visible);
    }

    @Override
    public void visitMaxs(int maxStack, int maxLocals) {
      if (collecting) { // ancoraggio mai raggiunto: il metodo resta com'era
        collecting = false;
        flushPrologue();
      }
      if (replaced) {
        super.visitMaxs(donor.maxStack, donor.maxLocals);
      } else {
        super.visitMaxs(maxStack, maxLocals);
      }
    }
  }
}
