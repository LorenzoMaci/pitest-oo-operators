package it.unict.tesi.pitest.oo.fixture;

/** Fixture: sorella con costruttore privato: NON deve essere scelta. */
public class Shy extends Animal {
  private Shy(String name) {
  }

  public static Shy create() {
    return new Shy("s");
  }

  @Override
  public String sound() {
    return "...";
  }
}
