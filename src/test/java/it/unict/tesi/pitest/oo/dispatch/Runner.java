package it.unict.tesi.pitest.oo.dispatch;

/** Donatore valido: usa un campo ereditato (energy). Ridefinisce anche hello. */
public class Runner extends Robot {
  @Override
  public String plan(int x) {
    energy = energy - 1;
    return "run" + (x * 2) + "/" + energy;
  }

  @Override
  public String hello() {
    return "runner";
  }
}
