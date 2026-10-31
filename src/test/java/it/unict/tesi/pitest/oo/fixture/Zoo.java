package it.unict.tesi.pitest.oo.fixture;

import java.util.ArrayList;
import java.util.List;

/**
 * Fixture: classe da mutare. Ogni metodo e' un caso della regola di validita'
 * (commento accanto: quanti mutanti OO_CLASS_SWAP ci si aspetta).
 */
public class Zoo {

  private Animal resident;

  /** return con tipo Animal: Cat, Cow, Hidden -> 3. */
  public Animal makeDog() {
    return new Dog("rex");
  }

  /** return con tipo Dog: nessuna sorella e' un Dog -> 0. */
  public Dog makeConcreteDog() {
    return new Dog("rex");
  }

  /** variabile locale dichiarata Animal -> 3. */
  public String animalSound() {
    Animal a = new Dog("a");
    return a.sound();
  }

  /** variabile locale dichiarata Dog e uso di un metodo solo di Dog -> 0. */
  public String dogFetch() {
    Dog d = new Dog("d");
    return d.fetch();
  }

  /** campo di tipo Animal -> 3. */
  public Animal fillResident() {
    resident = new Dog("f");
    return resident;
  }

  /** argomento di tipo Animal -> 3. */
  public String describeNew() {
    return describe(new Dog("n"));
  }

  private String describe(Animal a) {
    return a.sound();
  }

  /** new annidata come argomento di un'altra new -> 3 (la Box non ha sorelle). */
  public Box boxed() {
    return new Box(new Dog("b"));
  }

  /** chiamata diretta sul nuovo oggetto: tipo d'uso sconosciuto -> 0. */
  public String chained() {
    return new Dog("c").sound();
  }

  /** sorella per interfaccia -> 1 (Square). */
  public Shape makeShape() {
    return new Circle();
  }

  /** classe non del SUT -> 0. */
  public List<String> makeList() {
    return new ArrayList<>();
  }
}
