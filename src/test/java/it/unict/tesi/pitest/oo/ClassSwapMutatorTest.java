package it.unict.tesi.pitest.oo;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.pitest.classinfo.ClassName;
import org.pitest.classpath.ClassloaderByteArraySource;
import org.pitest.mutationtest.engine.Mutant;
import org.pitest.mutationtest.engine.MutationDetails;
import org.pitest.mutationtest.engine.gregor.GregorMutater;
import org.pitest.mutationtest.engine.gregor.MethodMutatorFactory;

/**
 * Test dell'operatore OO_CLASS_SWAP sulle classi del pacchetto fixture.
 * Usa il motore di mutazione vero di PITest (GregorMutater): gli stessi
 * passaggi che PITest esegue quando lancia l'operatore su un progetto.
 */
class ClassSwapMutatorTest {

  private static final String ZOO = "it.unict.tesi.pitest.oo.fixture.Zoo";
  private static final String OUTSIDER = "it.unict.tesi.pitest.oo.fixture.other.Outsider";

  private final GregorMutater mutater = new GregorMutater(
      new ClassloaderByteArraySource(getClass().getClassLoader()),
      m -> true, ClassSwapMutator.allVariants());

  private List<MutationDetails> mutationsOf(String className) {
    return mutater.findMutations(ClassName.fromString(className));
  }

  /** metodo mutato -> descrizioni dei mutanti, ordinate. */
  private Map<String, List<String>> byMethod(String className) {
    Map<String, List<String>> out = new TreeMap<>();
    for (MutationDetails d : mutationsOf(className)) {
      out.computeIfAbsent(d.getMethod(), k -> new java.util.ArrayList<>())
          .add(d.getDescription());
    }
    out.values().forEach(java.util.Collections::sort);
    return out;
  }

  // ------------------------------------------------------- quali mutanti nascono

  @Test
  void generatesExactlyTheExpectedSwapsInZoo() {
    Map<String, List<String>> m = byMethod(ZOO);
    assertThat(m.keySet()).containsExactlyInAnyOrder(
        "makeDog", "animalSound", "fillResident", "describeNew", "boxed", "makeShape");
    for (String method : new String[] {"makeDog", "animalSound", "fillResident",
        "describeNew", "boxed"}) {
      assertThat(m.get(method)).as(method).containsExactly(
          "OO_CLASS_SWAP: replaced instantiation of Dog with Cat",
          "OO_CLASS_SWAP: replaced instantiation of Dog with Cow",
          "OO_CLASS_SWAP: replaced instantiation of Dog with Hidden");
    }
    assertThat(m.get("makeShape")).containsExactly(
        "OO_CLASS_SWAP: replaced instantiation of Circle with Square");
    assertThat(mutationsOf(ZOO)).hasSize(16);
  }

  @Test
  void skipsSitesWhereTheSwapWouldBreakTheCode() {
    // tipo d'uso Dog, metodo solo di Dog, chiamata diretta, classe del JDK
    Map<String, List<String>> m = byMethod(ZOO);
    assertThat(m).doesNotContainKeys("makeConcreteDog", "dogFetch", "chained", "makeList");
  }

  @Test
  void neverPicksAbstractPrivateOrIncompatibleSiblings() {
    String all = mutationsOf(ZOO).stream().map(MutationDetails::getDescription)
        .collect(Collectors.joining("\n"));
    assertThat(all).doesNotContain("Bird", "Shy", "Fish");
  }

  @Test
  void respectsPackageVisibility() {
    assertThat(byMethod(OUTSIDER).get("make")).containsExactly(
        "OO_CLASS_SWAP: replaced instantiation of Dog with Cat",
        "OO_CLASS_SWAP: replaced instantiation of Dog with Cow");
  }

  @Test
  void everyMutantHasAUniqueIdentifier() {
    List<MutationDetails> all = mutationsOf(ZOO);
    assertThat(all.stream().map(MutationDetails::getId).distinct().count())
        .isEqualTo(all.size());
  }

  @Test
  void allVariantsShareTheNameButNotTheId() {
    List<MethodMutatorFactory> v = ClassSwapMutator.allVariants();
    assertThat(v).extracting(MethodMutatorFactory::getName).containsOnly("OO_CLASS_SWAP");
    assertThat(v.stream().map(MethodMutatorFactory::getGloballyUniqueId).distinct().count())
        .isEqualTo(ClassSwapMutator.VARIANTS);
  }

  // ------------------------------------------ i mutanti sono validi e funzionano

  @Test
  void everyMutantPassesTheJvmVerifier() throws Exception {
    for (String cls : new String[] {ZOO, OUTSIDER}) {
      for (MutationDetails d : mutationsOf(cls)) {
        Class<?> c = load(mutater.getMutation(d.getId()));
        assertThat(c.getName()).isEqualTo(cls); // il caricamento con verifica e' riuscito
      }
    }
  }

  @Test
  void swappedDogReallyBehavesLikeACat() throws Exception {
    Object zoo = mutantInstance("makeDog", "Cat");
    Method makeDog = zoo.getClass().getMethod("makeDog");
    Object animal = makeDog.invoke(zoo);
    assertThat(animal.getClass().getSimpleName()).isEqualTo("Cat");
    assertThat(animal.getClass().getMethod("sound").invoke(animal)).isEqualTo("meow");
  }

  @Test
  void swapThroughLocalVariableChangesBehaviour() throws Exception {
    Object zoo = mutantInstance("animalSound", "Cow");
    assertThat(zoo.getClass().getMethod("animalSound").invoke(zoo)).isEqualTo("moo");
  }

  @Test
  void swapThroughInterfaceChangesBehaviour() throws Exception {
    Object zoo = mutantInstance("makeShape", "Square");
    Object shape = zoo.getClass().getMethod("makeShape").invoke(zoo);
    assertThat(shape.getClass().getMethod("name").invoke(shape)).isEqualTo("square");
  }

  @Test
  void originalClassIsUntouchedWhenNoMutantIsActive() throws Exception {
    Object animal = Class.forName(ZOO).getMethod("makeDog")
        .invoke(Class.forName(ZOO).getDeclaredConstructor().newInstance());
    assertThat(animal.getClass().getSimpleName()).isEqualTo("Dog");
  }

  // ------------------------------------------------------------------ supporto

  private Object mutantInstance(String method, String sibling) throws Exception {
    MutationDetails d = mutationsOf(ZOO).stream()
        .filter(x -> x.getMethod().equals(method))
        .filter(x -> x.getDescription().endsWith(" with " + sibling))
        .findFirst().orElseThrow(AssertionError::new);
    return load(mutater.getMutation(d.getId())).getDeclaredConstructor().newInstance();
  }

  private Class<?> load(Mutant mutant) throws ClassNotFoundException {
    String name = mutant.getDetails().getClassName().asJavaName();
    MutantLoader loader = new MutantLoader(getClass().getClassLoader(), name, mutant.getBytes());
    return Class.forName(name, true, loader);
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
