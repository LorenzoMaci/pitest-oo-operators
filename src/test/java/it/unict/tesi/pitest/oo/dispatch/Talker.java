package it.unict.tesi.pitest.oo.dispatch;

/** Usa un metodo privato proprio: riceve, ma non e' un donatore. */
public class Talker extends Robot {
  @Override
  public String plan(int x) {
    return say(x);
  }

  private String say(int x) {
    return "talk" + x;
  }
}
