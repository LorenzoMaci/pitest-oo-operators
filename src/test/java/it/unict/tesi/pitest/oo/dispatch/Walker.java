package it.unict.tesi.pitest.oo.dispatch;

/** Donatore valido: usa un metodo ereditato (step) e un'asserzione. */
public class Walker extends Robot {
  @Override
  public String plan(int x) {
    assert x >= 0;
    return "walk" + (x + step());
  }
}
