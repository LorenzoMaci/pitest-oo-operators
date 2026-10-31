package it.unict.tesi.pitest.oo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Test dell'indice della gerarchia, sulle fixture. */
class SutIndexTest {

  private static final String P = "it/unict/tesi/pitest/oo/fixture/";
  private final SutIndex index = SutIndex.get();

  @Test
  void findsConcreteSiblingsInAlphabeticalOrder() {
    // Bird e' astratta, quindi esclusa; Fish e Shy sono sorelle (i filtri sul
    // costruttore si applicano dopo, nel planner)
    assertThat(index.siblingsOf(P + "Dog")).containsExactly(
        P + "Cat", P + "Cow", P + "Fish", P + "Hidden", P + "Shy");
  }

  @Test
  void findsSiblingsThroughSutInterfaces() {
    assertThat(index.siblingsOf(P + "Circle")).containsExactly(P + "Square");
  }

  @Test
  void subtypeWalksTheSutHierarchy() {
    assertThat(index.isSubtype(P + "Cat", P + "Animal")).isTrue();
    assertThat(index.isSubtype(P + "Cat", "java/lang/Object")).isTrue();
    assertThat(index.isSubtype(P + "Cat", P + "Dog")).isFalse();
    assertThat(index.isSubtype(P + "Square", P + "Shape")).isTrue();
  }

  @Test
  void instantiationRules() {
    String zoo = P + "Zoo";
    String outsider = P + "other/Outsider";
    assertThat(index.canInstantiate(zoo, P + "Cat", "(Ljava/lang/String;)V")).isTrue();
    assertThat(index.canInstantiate(zoo, P + "Fish", "(Ljava/lang/String;)V")).isFalse();
    assertThat(index.canInstantiate(zoo, P + "Shy", "(Ljava/lang/String;)V")).isFalse();
    assertThat(index.canInstantiate(zoo, P + "Bird", "(Ljava/lang/String;)V")).isFalse();
    assertThat(index.canInstantiate(zoo, P + "Hidden", "(Ljava/lang/String;)V")).isTrue();
    assertThat(index.canInstantiate(outsider, P + "Hidden", "(Ljava/lang/String;)V")).isFalse();
  }
}
