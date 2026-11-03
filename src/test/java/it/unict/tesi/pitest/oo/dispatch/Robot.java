package it.unict.tesi.pitest.oo.dispatch;

/** Fixture dell'operatore 2: padre astratto con il metodo da ridefinire. */
public abstract class Robot {
  protected int energy = 10;

  protected int step() {
    return 1;
  }

  /** Il "comportamento" di ogni robot: ogni sottoclasse lo ridefinisce. */
  public abstract String plan(int x);

  public String hello() {
    return "robot";
  }
}
