package it.unict.tesi.pitest.oo;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.pitest.bytecode.ASMVersion;
import org.pitest.reloc.asm.ClassReader;
import org.pitest.reloc.asm.ClassVisitor;
import org.pitest.reloc.asm.MethodVisitor;
import org.pitest.reloc.asm.Opcodes;

/**
 * Indice delle classi del sistema sotto test (SUT): per ogni classe il padre,
 * le interfacce, i modificatori e i costruttori.
 *
 * <p>Serve agli operatori OO per sapere quali classi sono "sorelle" (stesso
 * padre o stessa interfaccia del SUT) e quali costruttori hanno. L'indice
 * viene costruito leggendo i file .class dalle cartelle radice del SUT:
 * <ul>
 *   <li>la proprieta' di sistema {@value #ROOTS_PROPERTY} (piu' cartelle
 *       separate dal separatore di classpath del sistema operativo), oppure</li>
 *   <li>in sua assenza {@code <user.dir>/target/classes}, cioe' l'output di
 *       Maven del progetto da cui si lancia PITest.</li>
 * </ul>
 * Le stesse radici sono usate sia nel processo principale di PITest sia nei
 * processi "minion": in questo modo i mutanti generati (e i loro identificativi)
 * sono identici nei due processi.
 *
 * <p>Non si usa mai la reflection e non si carica nessuna classe: l'indice e'
 * deterministico e non ha effetti collaterali sul programma sotto test.
 */
final class SutIndex {

  static final String ROOTS_PROPERTY = "oo.sut.roots";
  private static final String OBJECT = "java/lang/Object";

  private static final Map<String, SutIndex> CACHE = new HashMap<>();

  /** Informazioni su una classe del SUT. */
  static final class ClassFacts {
    final String name;
    final int access;
    final String superName;
    final List<String> interfaces;
    /** descrittore del costruttore -> modificatori di accesso. */
    final Map<String, Integer> constructors = new TreeMap<>();
    /** metodi dichiarati (nome + descrittore, costruttori esclusi) -> modificatori. */
    final Map<String, Integer> methods = new TreeMap<>();
    /** campi dichiarati (nome) -> modificatori. */
    final Map<String, Integer> fields = new TreeMap<>();

    ClassFacts(String name, int access, String superName, String[] interfaces) {
      this.name = name;
      this.access = access;
      this.superName = superName;
      this.interfaces = interfaces == null ? Collections.emptyList()
          : Collections.unmodifiableList(Arrays.asList(interfaces));
    }

    boolean isConcreteClass() {
      return (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == 0;
    }
  }

  private final List<Path> roots;
  private final Map<String, ClassFacts> classes;

  private SutIndex(List<Path> roots) {
    this.roots = roots;
    this.classes = scan(roots);
  }

  /** L'indice per le radici configurate (calcolato una volta sola). */
  static synchronized SutIndex get() {
    List<Path> roots = configuredRoots();
    String key = roots.toString();
    return CACHE.computeIfAbsent(key, k -> new SutIndex(roots));
  }

  static List<Path> configuredRoots() {
    String prop = System.getProperty(ROOTS_PROPERTY);
    if (prop != null && !prop.trim().isEmpty()) {
      return Arrays.stream(prop.split(File.pathSeparator))
          .filter(s -> !s.trim().isEmpty())
          .map(s -> Paths.get(s.trim()).toAbsolutePath().normalize())
          .collect(Collectors.toList());
    }
    return Collections.singletonList(
        Paths.get(System.getProperty("user.dir"), "target", "classes")
            .toAbsolutePath().normalize());
  }

  // ------------------------------------------------------------- consultazione

  boolean contains(String internalName) {
    return classes.containsKey(internalName);
  }

  ClassFacts facts(String internalName) {
    return classes.get(internalName);
  }

  int size() {
    return classes.size();
  }

  /** I byte originali di una classe del SUT, letti dalle radici. */
  Optional<byte[]> bytes(String internalName) {
    for (Path root : roots) {
      Path file = root.resolve(internalName + ".class");
      if (Files.isRegularFile(file)) {
        try {
          return Optional.of(Files.readAllBytes(file));
        } catch (IOException e) {
          return Optional.empty();
        }
      }
    }
    return Optional.empty();
  }

  /**
   * Le classi "sorelle" di {@code c}, in ordine alfabetico: classi concrete del
   * SUT, diverse da {@code c}, che hanno lo stesso padre diretto di {@code c}
   * (escluso Object) oppure implementano direttamente un'interfaccia del SUT
   * che anche {@code c} implementa direttamente.
   */
  List<String> siblingsOf(String c) {
    ClassFacts cf = classes.get(c);
    if (cf == null) {
      return Collections.emptyList();
    }
    Set<String> sutInterfaces = cf.interfaces.stream()
        .filter(classes::containsKey)
        .collect(Collectors.toSet());
    return classes.values().stream()
        .filter(s -> !s.name.equals(c))
        .filter(ClassFacts::isConcreteClass)
        .filter(s -> (!OBJECT.equals(cf.superName) && cf.superName != null
                && cf.superName.equals(s.superName))
            || s.interfaces.stream().anyMatch(sutInterfaces::contains))
        .map(s -> s.name)
        .sorted()
        .collect(Collectors.toList());
  }

  /**
   * Vero se un oggetto di tipo {@code sub} puo' essere usato dove il codice
   * dichiara il tipo {@code target}. La risalita della gerarchia avviene solo
   * dentro il SUT; dei tipi esterni (JDK, librerie) si conoscono solo i nomi
   * dichiarati: e' una scelta conservativa e deterministica.
   */
  boolean isSubtype(String sub, String target) {
    if (sub.equals(target) || OBJECT.equals(target)) {
      return true;
    }
    Deque<String> todo = new ArrayDeque<>();
    Set<String> seen = new HashSet<>();
    todo.add(sub);
    while (!todo.isEmpty()) {
      String t = todo.poll();
      if (!seen.add(t)) {
        continue;
      }
      if (t.equals(target)) {
        return true;
      }
      ClassFacts f = classes.get(t);
      if (f != null) {
        if (f.superName != null) {
          todo.add(f.superName);
        }
        todo.addAll(f.interfaces);
      }
    }
    return false;
  }

  /**
   * Vero se dalla classe {@code from} si puo' scrivere {@code new s(...)} con
   * il costruttore di descrittore {@code ctorDesc}: la classe deve essere
   * pubblica o dello stesso pacchetto, il costruttore pubblico oppure (non
   * privato e) dello stesso pacchetto.
   */
  boolean canInstantiate(String from, String s, String ctorDesc) {
    ClassFacts sf = classes.get(s);
    if (sf == null || !sf.isConcreteClass()) {
      return false;
    }
    Integer ctorAccess = sf.constructors.get(ctorDesc);
    if (ctorAccess == null) {
      return false;
    }
    boolean samePackage = packageOf(from).equals(packageOf(s));
    boolean classOk = (sf.access & Opcodes.ACC_PUBLIC) != 0 || samePackage;
    boolean ctorOk = (ctorAccess & Opcodes.ACC_PUBLIC) != 0
        || ((ctorAccess & Opcodes.ACC_PRIVATE) == 0 && samePackage);
    return classOk && ctorOk;
  }

  /**
   * Le classi del SUT il cui padre diretto e' {@code parent}, in ordine
   * alfabetico (astratte comprese: e' chi le usa a decidere).
   */
  List<String> directSubclassesOf(String parent) {
    return classes.values().stream()
        .filter(f -> parent.equals(f.superName))
        .map(f -> f.name)
        .sorted()
        .collect(Collectors.toList());
  }

  /**
   * La classe del SUT che dichiara il metodo {@code nameAndDesc}, cercata
   * risalendo i padri a partire da {@code start}; {@code null} se la catena
   * esce dal SUT senza trovarlo (metodo di Object o di una libreria).
   */
  ClassFacts declaringMethod(String start, String nameAndDesc) {
    for (ClassFacts f = classes.get(start); f != null; f = classes.get(f.superName)) {
      if (f.methods.containsKey(nameAndDesc)) {
        return f;
      }
    }
    return null;
  }

  /** Come {@link #declaringMethod}, per un campo (cercato per nome). */
  ClassFacts declaringField(String start, String name) {
    for (ClassFacts f = classes.get(start); f != null; f = classes.get(f.superName)) {
      if (f.fields.containsKey(name)) {
        return f;
      }
    }
    return null;
  }

  static String packageOf(String internalName) {
    int i = internalName.lastIndexOf('/');
    return i < 0 ? "" : internalName.substring(0, i);
  }

  static String simpleName(String internalName) {
    return internalName.substring(internalName.lastIndexOf('/') + 1);
  }

  // ------------------------------------------------------------------ scansione

  private static Map<String, ClassFacts> scan(List<Path> roots) {
    Map<String, ClassFacts> out = new TreeMap<>();
    for (Path root : roots) {
      if (!Files.isDirectory(root)) {
        continue;
      }
      List<Path> files;
      try (Stream<Path> s = Files.walk(root)) {
        files = s.filter(p -> p.toString().endsWith(".class"))
            .filter(p -> !p.getFileName().toString().equals("module-info.class"))
            .filter(p -> !p.getFileName().toString().equals("package-info.class"))
            .sorted()
            .collect(Collectors.toList());
      } catch (IOException e) {
        continue;
      }
      for (Path f : files) {
        try {
          ClassFacts facts = read(Files.readAllBytes(f));
          out.putIfAbsent(facts.name, facts);
        } catch (IOException | RuntimeException e) {
          // file non leggibile o non valido: ignorato
        }
      }
    }
    return out;
  }

  private static ClassFacts read(byte[] bytes) {
    final ClassFacts[] holder = new ClassFacts[1];
    new ClassReader(bytes).accept(new ClassVisitor(ASMVersion.ASM_VERSION) {
      @Override
      public void visit(int version, int access, String name, String signature,
          String superName, String[] interfaces) {
        holder[0] = new ClassFacts(name, access, superName, interfaces);
      }

      @Override
      public MethodVisitor visitMethod(int access, String name, String descriptor,
          String signature, String[] exceptions) {
        if ("<init>".equals(name)) {
          if ((access & Opcodes.ACC_SYNTHETIC) == 0) {
            holder[0].constructors.put(descriptor, access);
          }
        } else if (!"<clinit>".equals(name)) {
          holder[0].methods.put(name + descriptor, access);
        }
        return null;
      }

      @Override
      public org.pitest.reloc.asm.FieldVisitor visitField(int access, String name,
          String descriptor, String signature, Object value) {
        holder[0].fields.put(name, access);
        return null;
      }
    }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    return holder[0];
  }
}
