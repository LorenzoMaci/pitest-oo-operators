package it.unict.tesi.pitest.oo.dispatch;

/**
 * Donatore valido con try/catch; non puo' ricevere (il suo corpo ha un
 * try/catch: vincolo tecnico della sostituzione in streaming).
 */
public class Careful extends Robot {
  @Override
  public String plan(int x) {
    try {
      return "careful" + (10 / x);
    } catch (ArithmeticException e) {
      return "zero";
    }
  }
}
