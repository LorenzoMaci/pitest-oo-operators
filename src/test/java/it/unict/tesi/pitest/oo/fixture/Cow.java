package it.unict.tesi.pitest.oo.fixture;

/** Fixture: sorella valida di Dog (stesso padre, stesso costruttore). */
public class Cow extends Animal {
  public Cow(String name) {
  }

  @Override
  public String sound() {
    return "moo";
  }
}
