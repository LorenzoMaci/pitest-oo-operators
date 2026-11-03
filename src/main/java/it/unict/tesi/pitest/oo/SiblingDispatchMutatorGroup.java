package it.unict.tesi.pitest.oo;

import java.util.List;
import java.util.Map;

import org.pitest.mutationtest.engine.gregor.MethodMutatorFactory;
import org.pitest.mutationtest.engine.gregor.config.MutatorGroup;

/**
 * Registra tutte le varianti di {@link SiblingDispatchMutator} sotto il nome
 * {@value SiblingDispatchMutator#NAME}, cosi' che nel pom basti scrivere
 * {@code <mutator>OO_SIBLING_DISPATCH</mutator>}.
 */
public final class SiblingDispatchMutatorGroup implements MutatorGroup {

  @Override
  public void register(Map<String, List<MethodMutatorFactory>> mutators) {
    mutators.put(SiblingDispatchMutator.NAME, SiblingDispatchMutator.allVariants());
  }
}
