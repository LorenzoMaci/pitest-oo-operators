package it.unict.tesi.pitest.oo.fixture;

/** Fixture: classe istanziata nei punti di mutazione. Ha un metodo in piu' (fetch). */
public class Dog extends Animal {
  public Dog(String name) {
  }

  @Override
  public String sound() {
    return "woof";
  }

  public String fetch() {
    return "ball";
  }
}
