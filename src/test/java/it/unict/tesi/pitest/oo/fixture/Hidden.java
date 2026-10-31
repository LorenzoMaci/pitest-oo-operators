package it.unict.tesi.pitest.oo.fixture;

/** Fixture: sorella visibile solo nel pacchetto: valida da Zoo, non da other.Outsider. */
class Hidden extends Animal {
  public Hidden(String name) {
  }

  @Override
  public String sound() {
    return "hidden";
  }
}
