package it.unict.tesi.pitest.oo;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.pitest.classinfo.ClassName;
import org.pitest.classpath.ClassloaderByteArraySource;
import org.pitest.mutationtest.engine.Mutant;
import org.pitest.mutationtest.engine.MutationDetails;
import org.pitest.mutationtest.engine.gregor.GregorMutater;
import org.pitest.mutationtest.engine.gregor.MethodMutatorFactory;
import org.pitest.reloc.asm.Opcodes;
import org.pitest.reloc.asm.tree.InsnList;
import org.pitest.reloc.asm.tree.InsnNode;
import org.pitest.reloc.asm.tree.LdcInsnNode;
import org.pitest.reloc.asm.tree.MethodInsnNode;

/**
 * Test dell'operatore OO_SIBLING_DISPATCH sulle classi del pacchetto
 * dispatch (una piccola gerarchia di "robot"). Come per l'operatore 1 si usa
 * il motore di mutazione vero di PITest (GregorMutater).
 */
class SiblingDispatchMutatorTest {

  private static final String P = "it.unict.tesi.pitest.oo.dispatch.";
  private static final String[] ROBOTS = {"Walker", "Runner", "Careful", "Sleeper",
      "Talker", "Counter", "Lambda", "Clone", "Twin", "other.Stranger"};

  private final GregorMutater mutater = new GregorMutater(
      new ClassloaderByteArraySource(getClass().getClassLoader()),
      m -> true, SiblingDispatchMutator.allVariants());

  private List<MutationDetails> mutationsOf(String simpleName) {
    return mutater.findMutations(ClassName.fromString(P + simpleName));
  }

  /** classe -> sorelle donatrici (ordinate), solo per il metodo plan. */
  private Map<String, List<String>> donorsByClass() {
    Map<String, List<String>> out = new TreeMap<>();
    for (String r : ROBOTS) {
      for (MutationDetails d : mutationsOf(r)) {
        assertThat(d.getMethod()).isEqualTo("plan");
        String desc = d.getDescription();
        out.computeIfAbsent(r, k -> new ArrayList<>())
            .add(desc.substring(desc.lastIndexOf(' ') + 1));
      }
    }
    out.values().forEach(Collections::sort);
    return out;
  }

  // ------------------------------------------------------- quali mutanti nascono

  @Test
  void generatesExactlyTheExpectedDonors() {
    Map<String, List<String>> m = donorsByClass();
    assertThat(m.get("Careful")).containsExactly("Clone", "Runner", "Stranger", "Twin", "Walker");
    List<String> all = java.util.Arrays.asList(
        "Careful", "Clone", "Runner", "Stranger", "Twin", "Walker");
    assertThat(m.get("Walker")).containsExactly("Careful", "Clone", "Runner", "Stranger", "Twin");
    assertThat(m.get("Runner")).containsExactly("Careful", "Clone", "Stranger", "Twin", "Walker");
    for (String r : new String[] {"Sleeper", "Talker", "Counter", "Lambda"}) {
      assertThat(m.get(r)).as(r).containsExactlyElementsOf(all);
    }
    // Clone e Twin hanno lo stesso corpo: lo scambio tra loro sarebbe equivalente
    assertThat(m.get("Clone")).containsExactly("Careful", "Runner", "Stranger", "Walker");
    assertThat(m.get("Twin")).containsExactly("Careful", "Runner", "Stranger", "Walker");
    assertThat(m.get("other.Stranger"))
        .containsExactly("Careful", "Clone", "Runner", "Twin", "Walker");
    assertThat(m.values().stream().mapToInt(List::size).sum()).isEqualTo(52);
  }

  @Test
  void excludesNonTransplantableAndTrivialBodies() {
    // metodo privato proprio, campo statico privato, lambda su this, return null
    assertThat(donorsByClass().values().stream().flatMap(List::stream))
        .doesNotContain("Talker", "Counter", "Lambda", "Sleeper");
  }

  @Test
  void neverMutatesTheParentOrUnsharedMethods() {
    assertThat(mutationsOf("Robot")).isEmpty(); // il padre non ha un padre del SUT
    // hello e' ridefinito solo da Runner: nessuna sorella lo implementa
    assertThat(mutationsOf("Runner")).extracting(MutationDetails::getMethod)
        .containsOnly("plan");
  }

  @Test
  void everyMutantHasAUniqueIdentifier() {
    List<MutationDetails> all = new ArrayList<>();
    for (String r : ROBOTS) {
      all.addAll(mutationsOf(r));
    }
    assertThat(all.stream().map(MutationDetails::getId).distinct().count())
        .isEqualTo(all.size());
  }

  @Test
  void allVariantsShareTheNameButNotTheId() {
    List<MethodMutatorFactory> v = SiblingDispatchMutator.allVariants();
    assertThat(v).extracting(MethodMutatorFactory::getName).containsOnly("OO_SIBLING_DISPATCH");
    assertThat(v.stream().map(MethodMutatorFactory::getGloballyUniqueId).distinct().count())
        .isEqualTo(SiblingDispatchMutator.VARIANTS);
  }

  // ------------------------------------------ i mutanti sono validi e funzionano

  @Test
  void everyMutantPassesTheJvmVerifierAndRuns() throws Exception {
    int checked = 0;
    for (String r : ROBOTS) {
      for (MutationDetails d : mutationsOf(r)) {
        Object robot = instance(mutater.getMutation(d.getId()));
        Object result = robot.getClass().getMethod("plan", int.class).invoke(robot, 2);
        assertThat(result).as(d.getDescription()).isInstanceOf(String.class);
        checked++;
      }
    }
    assertThat(checked).isEqualTo(52);
  }

  @Test
  void sleeperReallyBehavesLikeAWalker() throws Exception {
    assertThat(plan("Sleeper", "Walker", 3)).isEqualTo("walk4");
  }

  @Test
  void inheritedFieldIsReadFromTheReceiver() throws Exception {
    // il corpo di Runner usa energy, ereditato da Robot: ora e' quello del Walker
    assertThat(plan("Walker", "Runner", 2)).isEqualTo("run4/9");
  }

  @Test
  void tryCatchOfTheDonorIsCopiedToo() throws Exception {
    assertThat(plan("Sleeper", "Careful", 0)).isEqualTo("zero");
    assertThat(plan("Sleeper", "Careful", 5)).isEqualTo("careful2");
  }

  @Test
  void receiverTryCatchIsDroppedWithItsBody() throws Exception {
    assertThat(plan("Careful", "Walker", 2)).isEqualTo("walk3");
  }

  @Test
  void mutantIsAnchoredAfterTheLeadingAssertion() {
    // in Walker la prima istruzione e' il controllo dell'assert: il mutante
    // deve stare dopo, altrimenti il filtro standard di PITest lo scarterebbe
    MutationDetails onWalker = mutationsOf("Walker").get(0);
    MutationDetails onClone = mutationsOf("Clone").get(0);
    assertThat(onWalker.getInstructionIndex()).isGreaterThan(onClone.getInstructionIndex());
  }

  @Test
  void donorAssertionsAreSkippedWhenTheReceiverHasNone() throws Exception {
    // con le asserzioni attive, Walker.plan(-1) fallirebbe sull'assert;
    // in Stranger (altro pacchetto, nessuna assert) l'assert del donatore e' saltata
    assertThat(plan("other.Stranger", "Walker", -1)).isEqualTo("walk0");
  }

  @Test
  void otherMethodsOfTheReceiverAreUntouched() throws Exception {
    Object runner = mutantInstance("Runner", "Walker");
    assertThat(runner.getClass().getMethod("hello").invoke(runner)).isEqualTo("runner");
  }

  // ----------------------------------------------------------- corpi banali

  @Test
  void recognisesTrivialBodies() {
    assertThat(DispatchPlanner.isTrivial(body(new InsnNode(Opcodes.ACONST_NULL),
        new InsnNode(Opcodes.ARETURN)))).isTrue();
    assertThat(DispatchPlanner.isTrivial(body(new InsnNode(Opcodes.ICONST_0),
        new InsnNode(Opcodes.IRETURN)))).isTrue();
    assertThat(DispatchPlanner.isTrivial(body(new MethodInsnNode(Opcodes.INVOKESTATIC,
        "java/util/Optional", "empty", "()Ljava/util/Optional;", false),
        new InsnNode(Opcodes.ARETURN)))).isTrue();
    assertThat(DispatchPlanner.isTrivial(body(new LdcInsnNode("meow"),
        new InsnNode(Opcodes.ARETURN)))).isFalse();
  }

  // ------------------------------------------------------------------ supporto

  private static InsnList body(org.pitest.reloc.asm.tree.AbstractInsnNode... insns) {
    InsnList l = new InsnList();
    for (org.pitest.reloc.asm.tree.AbstractInsnNode i : insns) {
      l.add(i);
    }
    return l;
  }

  private String plan(String receiver, String donor, int x) throws Exception {
    Object robot = mutantInstance(receiver, donor);
    Method plan = robot.getClass().getMethod("plan", int.class);
    return (String) plan.invoke(robot, x);
  }

  private Object mutantInstance(String receiver, String donor) throws Exception {
    MutationDetails d = mutationsOf(receiver).stream()
        .filter(m -> m.getDescription().endsWith(" " + SutIndex.simpleName(
            donor.replace('.', '/'))))
        .findFirst().orElseThrow(AssertionError::new);
    return instance(mutater.getMutation(d.getId()));
  }

  private Object instance(Mutant mutant) throws Exception {
    String name = mutant.getDetails().getClassName().asJavaName();
    MutantLoader loader = new MutantLoader(getClass().getClassLoader(), name, mutant.getBytes());
    return Class.forName(name, true, loader).getDeclaredConstructor().newInstance();
  }

  /** Carica la classe mutata al posto dell'originale; tutto il resto dal padre. */
  private static final class MutantLoader extends ClassLoader {
    private final String name;
    private final byte[] bytes;

    MutantLoader(ClassLoader parent, String name, byte[] bytes) {
      super(parent);
      this.name = name;
      this.bytes = bytes;
    }

    @Override
    protected Class<?> loadClass(String n, boolean resolve) throws ClassNotFoundException {
      if (!n.equals(name)) {
        return super.loadClass(n, resolve);
      }
      synchronized (getClassLoadingLock(n)) {
        Class<?> c = findLoadedClass(n);
        if (c == null) {
          c = defineClass(n, bytes, 0, bytes.length);
        }
        if (resolve) {
          resolveClass(c);
        }
        return c;
      }
    }
  }
}
