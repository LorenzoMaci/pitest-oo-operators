package it.unict.tesi.pitest.oo;

import java.util.List;
import java.util.Map;

import org.pitest.mutationtest.engine.gregor.MethodMutatorFactory;
import org.pitest.mutationtest.engine.gregor.config.MutatorGroup;

/**
 * Registra tutte le varianti di {@link ClassSwapMutator} sotto il nome
 * {@value ClassSwapMutator#NAME}, cosi' che nel pom basti scrivere
 * {@code <mutator>OO_CLASS_SWAP</mutator>}.
 */
public final class ClassSwapMutatorGroup implements MutatorGroup {

  @Override
  public void register(Map<String, List<MethodMutatorFactory>> mutators) {
    mutators.put(ClassSwapMutator.NAME, ClassSwapMutator.allVariants());
  }
}
