package it.unict.tesi.pitest.oo.dispatch.other;

import it.unict.tesi.pitest.oo.dispatch.Robot;

/**
 * Sorella in un altro pacchetto e senza asserzioni: dai donatori riceve il
 * corpo con le asserzioni saltate.
 */
public class Stranger extends Robot {
  @Override
  public String plan(int x) {
    return "stranger" + x;
  }
}
