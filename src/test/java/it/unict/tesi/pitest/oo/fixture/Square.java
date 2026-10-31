package it.unict.tesi.pitest.oo.fixture;

/** Fixture: sorella "per interfaccia" di Circle. */
public class Square implements Shape {
  @Override
  public String name() {
    return "square";
  }
}
