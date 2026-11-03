package it.unict.tesi.pitest.oo;

import java.util.ArrayList;
import java.util.List;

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
 * <p><b>Come avviene la sostituzione.</b> Il metodo viene letto in streaming:
 * alla prima istruzione l'operatore registra il mutante presso PITest (cosi' il
 * mutante e' associato alla prima riga del metodo, che PITest usa per scegliere
 * i test che lo coprono); se PITest chiede di attivarlo, emette il corpo della
 * sorella e scarta tutto il resto del corpo originale.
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
    List<DispatchPlanner.Donor> donors = DispatchPlanner.forClass(owner)
        .donorsOf(methodInfo.getName(), methodInfo.getMethodDescriptor());
    if (donors.size() <= variant) {
      return null; // nessuna sorella per questa variante
    }
    String description = NAME + ": " + SutIndex.simpleName(owner) + "."
        + methodInfo.getName() + " now runs the implementation of "
        + SutIndex.simpleName(donors.get(variant).donorClass);
    return new TransplantVisitor(context, donors.get(variant), description, methodVisitor);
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
   * Lascia passare il metodo originale finche' non incontra la prima
   * istruzione; li' decide. Se il mutante e' attivo emette il corpo del
   * donatore e da quel momento scarta il corpo originale (istruzioni,
   * etichette, righe, variabili locali), lasciando passare solo la chiusura
   * del metodo.
   */
  private final class TransplantVisitor extends MethodVisitor {

    private final MutationContext context;
    private final DispatchPlanner.Donor donor;
    private final String description;
    private boolean decided;
    private boolean replaced;

    TransplantVisitor(MutationContext context, DispatchPlanner.Donor donor,
        String description, MethodVisitor next) {
      super(ASMVersion.ASM_VERSION, next);
      this.context = context;
      this.donor = donor;
      this.description = description;
    }

    /** Chiamato a ogni istruzione: vero se l'istruzione va inoltrata. */
    private boolean pass() {
      if (!decided) {
        decided = true;
        MutationIdentifier id = context.registerMutation(SiblingDispatchMutator.this,
            description);
        if (context.shouldMutate(id)) {
          replaced = true;
          donor.emit(mv);
        }
      }
      return !replaced;
    }

    // ---- istruzioni

    @Override
    public void visitInsn(int opcode) {
      if (pass()) {
        super.visitInsn(opcode);
      }
    }

    @Override
    public void visitIntInsn(int opcode, int operand) {
      if (pass()) {
        super.visitIntInsn(opcode, operand);
      }
    }

    @Override
    public void visitVarInsn(int opcode, int var) {
      if (pass()) {
        super.visitVarInsn(opcode, var);
      }
    }

    @Override
    public void visitTypeInsn(int opcode, String type) {
      if (pass()) {
        super.visitTypeInsn(opcode, type);
      }
    }

    @Override
    public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
      if (pass()) {
        super.visitFieldInsn(opcode, owner, name, descriptor);
      }
    }

    @Override
    public void visitMethodInsn(int opcode, String owner, String name, String descriptor,
        boolean isInterface) {
      if (pass()) {
        super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
      }
    }

    @Override
    public void visitInvokeDynamicInsn(String name, String descriptor, Handle bsm,
        Object... bsmArgs) {
      if (pass()) {
        super.visitInvokeDynamicInsn(name, descriptor, bsm, bsmArgs);
      }
    }

    @Override
    public void visitJumpInsn(int opcode, Label label) {
      if (pass()) {
        super.visitJumpInsn(opcode, label);
      }
    }

    @Override
    public void visitLdcInsn(Object value) {
      if (pass()) {
        super.visitLdcInsn(value);
      }
    }

    @Override
    public void visitIincInsn(int var, int increment) {
      if (pass()) {
        super.visitIincInsn(var, increment);
      }
    }

    @Override
    public void visitTableSwitchInsn(int min, int max, Label dflt, Label... labels) {
      if (pass()) {
        super.visitTableSwitchInsn(min, max, dflt, labels);
      }
    }

    @Override
    public void visitLookupSwitchInsn(Label dflt, int[] keys, Label[] labels) {
      if (pass()) {
        super.visitLookupSwitchInsn(dflt, keys, labels);
      }
    }

    @Override
    public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
      if (pass()) {
        super.visitMultiANewArrayInsn(descriptor, numDimensions);
      }
    }

    // ---- elementi del corpo originale da scartare dopo la sostituzione

    @Override
    public void visitLabel(Label label) {
      if (!replaced) {
        super.visitLabel(label);
      }
    }

    @Override
    public void visitLineNumber(int line, Label start) {
      if (!replaced) {
        super.visitLineNumber(line, start);
      }
    }

    @Override
    public void visitFrame(int type, int numLocal, Object[] local, int numStack,
        Object[] stack) {
      if (!replaced) {
        super.visitFrame(type, numLocal, local, numStack, stack);
      }
    }

    @Override
    public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
      if (!replaced) {
        super.visitTryCatchBlock(start, end, handler, type);
      }
    }

    @Override
    public void visitLocalVariable(String name, String descriptor, String signature,
        Label start, Label end, int index) {
      if (!replaced) {
        super.visitLocalVariable(name, descriptor, signature, start, end, index);
      }
    }

    @Override
    public AnnotationVisitor visitInsnAnnotation(int typeRef, TypePath typePath,
        String descriptor, boolean visible) {
      return replaced ? null : super.visitInsnAnnotation(typeRef, typePath, descriptor, visible);
    }

    @Override
    public AnnotationVisitor visitTryCatchAnnotation(int typeRef, TypePath typePath,
        String descriptor, boolean visible) {
      return replaced ? null
          : super.visitTryCatchAnnotation(typeRef, typePath, descriptor, visible);
    }

    @Override
    public AnnotationVisitor visitLocalVariableAnnotation(int typeRef, TypePath typePath,
        Label[] start, Label[] end, int[] index, String descriptor, boolean visible) {
      return replaced ? null : super.visitLocalVariableAnnotation(typeRef, typePath, start,
          end, index, descriptor, visible);
    }

    @Override
    public void visitMaxs(int maxStack, int maxLocals) {
      if (replaced) {
        super.visitMaxs(donor.maxStack, donor.maxLocals);
      } else {
        super.visitMaxs(maxStack, maxLocals);
      }
    }
  }
}
