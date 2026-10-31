package it.unict.tesi.pitest.oo.fixture;

/** Fixture: sorella valida di Dog (stesso padre, stesso costruttore). */
public class Cat extends Animal {
  public Cat(String name) {
  }

  @Override
  public String sound() {
    return "meow";
  }
}
