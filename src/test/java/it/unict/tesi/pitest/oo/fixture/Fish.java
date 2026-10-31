package it.unict.tesi.pitest.oo.fixture;

/** Fixture: sorella con costruttore diverso (int): NON deve essere scelta. */
public class Fish extends Animal {
  public Fish(int fins) {
  }

  @Override
  public String sound() {
    return "blub";
  }
}
