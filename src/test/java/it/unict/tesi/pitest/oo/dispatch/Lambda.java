package it.unict.tesi.pitest.oo.dispatch;

import java.util.function.Supplier;

/** Una lambda che cattura this: riceve, ma non e' un donatore. */
public class Lambda extends Robot {
  @Override
  public String plan(int x) {
    Supplier<String> s = () -> "lambda" + energy;
    return s.get();
  }
}
