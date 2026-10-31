package it.unict.tesi.pitest.oo.fixture.other;

import it.unict.tesi.pitest.oo.fixture.Animal;
import it.unict.tesi.pitest.oo.fixture.Dog;

/** Fixture: da un altro pacchetto la sorella Hidden non e' istanziabile -> 2 (Cat, Cow). */
public class Outsider {
  public Animal make() {
    return new Dog("x");
  }
}
