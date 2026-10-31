package it.unict.tesi.pitest.oo.fixture;

/** Fixture: contenitore il cui costruttore riceve un Animal. Nessuna sorella. */
public class Box {
  private final Animal content;

  public Box(Animal content) {
    this.content = content;
  }

  public Animal content() {
    return content;
  }
}
