package it.unict.tesi.pitest.oo.dispatch;

/**
 * Stesso corpo di Walker (senza assert): da Walker riceverebbe un corpo
 * diverso solo per l'asserzione; da se stessa nulla. Serve a verificare che un
 * corpo identico non generi mutanti: Twin ha lo stesso corpo di Clone.
 */
public class Clone extends Robot {
  @Override
  public String plan(int x) {
    return "walk" + (x + step());
  }
}
