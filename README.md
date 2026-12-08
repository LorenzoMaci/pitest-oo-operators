# pitest-oo-operators

Plugin per [PITest](https://pitest.org) 1.15.0 che aggiunge due **operatori di mutazione orientati agli oggetti**, pensati per i difetti legati a ereditarietà e polimorfismo, che gli operatori standard di PITest non rappresentano.

Il progetto è stato sviluppato per la tesi di laurea triennale in Informatica *"Estensione del tool di Mutation Testing PITest con operatori per lo scambio di classi e di istanze"* (Lorenzo Maci, Università degli Studi di Catania, A.A. 2025–2026, relatore Prof. Emiliano Alessio Tramontana).

## Gli operatori

| Operatore | Cosa fa | Esempio (JPacman) |
|---|---|---|
| `OO_CLASS_SWAP` | Sostituisce la classe istanziata con una classe sorella: `new C(args)` diventa `new S(args)` | `new Blinky(...)` → `new Pinky(...)` |
| `OO_SIBLING_DISPATCH` | Fa eseguire a un metodo ridefinito il corpo dello stesso metodo di una classe sorella | `Pinky.nextAiMove()` esegue la strategia di `Blinky` |

Un mutante viene generato solo se rispetta le **regole di validità** descritte nella tesi (capitoli 3 e 4): per esempio la sorella deve avere un costruttore con gli stessi parametri ed essere compatibile con il tipo in cui l'oggetto viene usato, oppure il corpo copiato deve usare solo membri che anche la classe ricevente possiede. Le regole sono prudenti: nel dubbio il mutante non viene generato, così da evitare mutanti non validi.

## Struttura

| Classe | Ruolo |
|---|---|
| `SutIndex` | Indice del sistema sotto test (padri, interfacce, costruttori, metodi, campi), costruito leggendo i file `.class` con ASM, senza caricare le classi |
| `SwapPlanner` | Applica le regole dell'operatore 1 e calcola, per ogni `new`, le sorelle valide |
| `ClassSwapMutator` | Visitor che applica la sostituzione al bytecode (16 varianti) |
| `DispatchPlanner` | Applica le regole dell'operatore 2 e prepara i corpi da trapiantare |
| `SiblingDispatchMutator` | Visitor che sostituisce il corpo del metodo (16 varianti) |
| `ClassSwapMutatorGroup`, `SiblingDispatchMutatorGroup` | Registrano le varianti sotto un unico nome |

Gli operatori sono registrati presso PITest tramite `META-INF/services`. I test (JUnit 5, 29 test su classi di prova) sono in `src/test`.

## Requisiti

- Java 8 o superiore
- Maven 3
- PITest 1.15.0 (`pitest-maven`)

## Compilazione

```
mvn clean install
```

Il comando esegue i test e installa `it.unict.tesi:pitest-oo-operators:0.2.0` nel repository Maven locale.

## Utilizzo

Aggiungere il plugin come dipendenza di `pitest-maven` nel `pom.xml` del progetto da analizzare e selezionare gli operatori per nome:

```xml
<plugin>
  <groupId>org.pitest</groupId>
  <artifactId>pitest-maven</artifactId>
  <version>1.15.0</version>
  <dependencies>
    <dependency>
      <groupId>it.unict.tesi</groupId>
      <artifactId>pitest-oo-operators</artifactId>
      <version>0.2.0</version>
    </dependency>
  </dependencies>
  <configuration>
    <mutators>
      <mutator>OO_CLASS_SWAP</mutator>
      <mutator>OO_SIBLING_DISPATCH</mutator>
    </mutators>
    <jvmArgs>
      <value>-Doo.sut.roots=${project.build.outputDirectory}</value>
    </jvmArgs>
  </configuration>
</plugin>
```

Poi:

```
mvn test-compile pitest:mutationCoverage
```

La proprietà `oo.sut.roots` indica la cartella dei file `.class` del sistema sotto test; se manca viene usata `target/classes`. Per usare anche gli operatori standard, basta elencarli insieme a quelli OO in `<mutators>`.

I mutanti OO compaiono nei report di PITest (HTML, XML, CSV) come tutti gli altri, con descrizioni come:

```
OO_CLASS_SWAP: replaced instantiation of Blinky with Pinky
OO_SIBLING_DISPATCH: Pinky.nextAiMove now runs the implementation of Blinky
```

## Caso di studio

Il plugin è stato valutato su [JPacman](https://github.com/SERG-Delft/jpacman-framework) (TU Delft): 28 mutanti OO generati, un solo mutante equivalente. I risultati sono descritti nel capitolo 5 della tesi.
