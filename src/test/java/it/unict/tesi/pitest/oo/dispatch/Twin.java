package it.unict.tesi.pitest.oo.dispatch;

/** Corpo identico a Clone: lo scambio Twin <- Clone (e viceversa) e' escluso. */
public class Twin extends Robot {
  @Override
  public String plan(int x) {
    return "walk" + (x + step());
  }
}
