package it.unict.tesi.pitest.oo.dispatch;

/** Usa un campo statico privato proprio: riceve, ma non e' un donatore. */
public class Counter extends Robot {
  private static int calls;

  @Override
  public String plan(int x) {
    calls++;
    return "count" + calls;
  }
}
