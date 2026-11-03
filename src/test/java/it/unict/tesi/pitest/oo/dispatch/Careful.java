package it.unict.tesi.pitest.oo.dispatch;

/** Donatore e ricevente con try/catch: il blocco va copiato o scartato correttamente. */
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
