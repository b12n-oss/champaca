# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions will
follow [Semantic Versioning](https://semver.org/) once there is a first
release.

Each entry goes under the kind of change it is: **Added** for something that
works now and didn't (grouped by area), **Changed** for behavior a program
may notice, usually champaca coming into line with the JVM, **Fixed** for
bugs, **Performance** for speed and memory, and **Internal** for refactors
with no change in behavior. New entries go first in their group, and each
names the check that covers it.

## [Unreleased]

The first public version. Champaca is still experimental: the
[limitations](docs/guide/limitations.md) page lists what is missing.

### Added

#### Foundations

- **A Java runtime inside jolt.** Each method's bytecode becomes Chez Scheme
  source the first time it's called, and jolt compiles that to native code.
  Java objects are Chez records in jolt's heap. The JDK's own classes come
  from `$JAVA_HOME/lib/modules` (JDK 25), and the JDK boots as it does on a
  JVM, module system included.
- **The jolt API** (`champaca.api`): `invoke`, `invoke-static`, `construct`,
  fields, overloads picked from the arguments as `javac` picks them, jolt fns
  as single-method interfaces, `->clj` and the data conversions, `proxy`,
  and `define-class` for real Java classes (constructors, statics, static
  initializers, annotations) whose methods are jolt fns.
- `champaca.api/init!` takes the launcher's other module options next to
  `:add-modules`: `:limit-modules`, `:add-opens`, `:add-exports`,
  `:add-reads` and `:enable-native-access`, each a vector or one string as
  on the command line (`examples/module_options.clj`).
- **A `java`-like launcher** (`champaca.main`): `-cp` with wildcards, `-jar`,
  `-D`, `-ea`/`-da`, `-p`/`-m` and the module options, source files, preview
  features, `-version`, and the JDK's rules for finding `main`.
- **JDK areas checked against HotSpot**: reflection, annotations and records,
  method handles, VarHandles and invokedynamic, threads and monitors, stack
  traces, class loaders and classes defined at run time, serialization,
  files, TCP and UDP sockets, selectors, child processes, memory segments,
  downcalls and upcalls through `java.lang.foreign`, helpful
  NullPointerException messages, and HotSpot's error texts for linkage,
  class format and cast failures.
- **Class files from before Java 6**: `jsr`, `jsr_w` and `ret`, which javac
  1.4 and earlier compiled every `finally` into, so old jars such as
  commons-lang 2.4 run (its `SerializationUtils` failed with "opcode not in
  spike: jsr").
- **Libraries and frameworks**: commons-lang3, commons-lang 2.4, gson,
  jsoup, Jackson, Caffeine, Guava, SLF4J and SnakeYAML match HotSpot's output (`jolt libs`),
  and Spring Boot 4.1.2 and Quarkus 3.40.1 applications start in every
  packaging (`jolt bench`). Spring PetClinic serves eleven pages the same
  as HotSpot's, timed as a server by `jolt bench petclinic`.
- **Caches**: a startup cache for the JDK's boot and compiled methods, and a
  library cache for classes from jars, directories and class loaders, each
  keyed by the bytes it was built from. The startup cache is also keyed by
  the jolt version, so a jolt upgrade never runs code compiled against the
  old one.
- **App bundles**: `jolt bundle` builds a directory that runs a program with
  no JDK installed.
- **Tasks**: `jolt test` (every test program against HotSpot's recorded
  output, plus the examples), `jolt battery`, `jolt linux`, `jolt libs`,
  `jolt bench`, `jolt prof`, `jolt heap`, `jolt metrics`, `jolt nrepl`, `jolt ffi:release`, `jolt warm`
  and the docs site tasks.
- Guides under `docs/guide/` (`jvm-languages` for Clojure, Groovy, Scala, Kawa, ABCL and Kotlin), `CONTRIBUTING.md`, and SPDX license headers
  on the sources, task files and scripts.
- **`jolt port`** and `champaca.port`: a class's static methods written
  out as jolt functions that use jolt's own `String`, `StringBuilder`,
  arrays and `clojure.core`, so they need neither champaca nor a JDK. A
  loop becomes `loop` and `recur`, int arithmetic the unchecked int
  operations, and each JDK call goes through a rule, which may carry a
  condition. A method with anything no rule covers is left with the
  reason, and each port is checked against its method by
  `champaca.portcheck`. A `char[]` is read and written as chars, and a
  `String[]` can be made and stored into. On commons-lang 2.4's
  `StringUtils` it ports 149 of 160 static methods, every one checked and
  agreeing. A call of a static method of another class of the program
  brings that method along, as a function named with its class, and a
  `static final` field holding a number, a string, null or an empty array
  is a `def`.
  `examples/port.clj`.
- **`champaca.portcheck`**, a check for a jolt function written to replace a
  Java static method. It runs both on the same generated inputs (the Java
  side by champaca, from the class file) and compares the result, the
  exception's class and what the call did to its array and list arguments.
  `examples/portcheck.clj` checks eleven ports and then eleven versions with
  a bug put in, each of which the check has to report. `jolt bench:port`
  times the same methods on HotSpot, champaca and jolt.
- **Structured method code** (`CHAMPACA_STRUCTURED=1`): a pass over each
  method's generated form, before it's compiled, that moves a block called
  from one place to that place and drops the `let`s that only rename a local
  or a constant. The operations and their order stay, so the output of a
  program doesn't change; the code is shorter and reads closer to the Java.
  Methods with exception handlers are left as generated for now.
  `CHAMPACA_STRUCTURED_TRACE=<file>` writes the result. `jolt test` runs six
  programs with it on, and the whole suite passes with it.
- **`jolt warm`**, a training run for the startup cache. It compiles the JDK
  paths programs reach early, so a first `String.format`, `SecureRandom` or
  time zone no longer costs seconds. A program using all three went from
  16.0 s to 0.93 s on a fresh cache.

#### Networking

- Multicast works: `DatagramChannel.join`, `MembershipKey.drop`, `block`
  and `unblock`, and `MulticastSocket.joinGroup`/`leaveGroup`, for IPv4 and
  IPv6 groups, source-specific joins included, with the JDK's refusals of
  what macOS can't filter, where every join stopped at an
  `UnsatisfiedLinkError` (`test/java/MulticastCheck.java`, the same as
  HotSpot on a Mac and in a Linux container).
- Sockets speak IPv6. The JDK is told IPv6 is there when it is, as on the
  JVM, so sockets are dual stack, `::1` and other IPv6 literals connect and
  bind, lookups return IPv6 addresses too, and `NetworkInterface` lists
  IPv6 addresses (on a Mac every interface matched the JVM's).
  `test/java/Ipv6Check.java` covers TCP, the NIO channels, UDP, lookups and
  the loopback interface. `-Djava.net.preferIPv4Stack=true` turns it off.

#### Files and processes

- `ProcessHandle` knows processes as the JVM does: start times (so a handle
  to a process that has gone never signals one that reused its pid),
  `children()`, `descendants()` and `allProcesses()`, and `Info`'s command,
  arguments, command line, user, start time and CPU time, where `Info` was
  empty and `children()` stopped at a missing native
  (`test/java/ProcessHandleCheck.java`, the same as HotSpot on macOS and
  Linux).
- `java.util.prefs` works: on macOS through CFPreferences, in the layout
  HotSpot leaves in `~/Library/Preferences`, so each reads the other's
  nodes, and on Linux through `~/.java` with its lock files, where both
  threw `UnsatisfiedLinkError` (`test/java/PrefsCheck.java`).
- `Files.getFileStore` and `FileSystem.getFileStores` work, on macOS and
  Linux, with the JVM's mount entries. They failed with an
  `UnsatisfiedLinkError` (`test/java/FileStoreCheck.java`).
- Setting a file's creation time works on macOS (`BasicFileAttributeView.setTimes`
  through `setattrlist`), where it threw `UnsatisfiedLinkError`, so
  commons-io's `FileUtils.copyFile`, which keeps the source's times, works
  too. commons-io 2.17.0 is the thirteenth library `jolt libs` checks
  (`test/java/FileTimesCheck.java`, `test/libs/Cio.java`).
- `available()` on a pipe, a terminal or a socket's file descriptor counts
  the bytes waiting, as the JVM asks the kernel, where it was 0, and standard
  input's counts what champaca has buffered too
  (`test/java/AvailableCheck.java`).
- A program can install its own signal handlers with `sun.misc.Signal`, so
  a server's handler for USR1 or WINCH runs as on HotSpot: on a daemon
  thread named `SIGUSR1 handler`, with the handler a registration replaced
  handed back. QUIT, KILL, STOP, SEGV, BUS, FPE and ILL are refused with
  HotSpot's message. The JDK's own handlers for TERM, INT and HUP are
  registered as HotSpot registers them, so a program's handler for one of
  those replaces the shutdown and putting the old one back restores it.
  That holds for `champaca.main`. Booted from jolt with `champaca.api`, the
  JDK's own registration of TERM, INT and HUP is refused, so they stay
  jolt's and Ctrl-C still interrupts a REPL; Java code that registers one
  of them after boot gets it.
  `new Signal("USR2")` threw `Unknown signal` before, and still does on a
  jolt older than 0.8.28, which has no `sun.misc.Signal` for the natives to
  call; TERM, INT and HUP run the shutdown hooks either way
  (`test/java/SignalHandlerCheck.java`).

#### Monitoring and management

- `ManagementFactory.getCompilationMXBean()` answers, where it was null as on a
  JVM without a JIT: `sun.management.compiler` names champaca's JIT, and the
  total compilation time is the time spent translating and compiling methods
  (`test/java/CompilationBeanCheck.java`).
- GC notifications: a listener on a garbage collector bean hears each
  collection as the JDK's `GarbageCollectionNotificationInfo`, with its
  action, cause and `GcInfo`, on a daemon `Notification Thread`, as on
  HotSpot, so GC pause metrics work; `getLastGcInfo` answers too
  (`test/java/GcNotificationCheck.java`).
- `ManagementFactory` lists a memory pool, `Chez heap`, and a garbage
  collector, `Chez`, where both lists were empty: the pool reports Chez's
  heap usage and peak, the collector Chez's collection count and time, and
  the MBean server lists them (`test/java/MemoryBeanCheck.java`).
- `ThreadMXBean` gives `ThreadInfo`, thread dumps and deadlock detection,
  where each stopped at a missing native. A thread's info says what it blocks
  or waits on and who owns that lock, how often it blocked and waited (with
  times once contention monitoring is on), the monitors and ownable
  synchronizers it holds, and its stack, the native it waits in on top as
  HotSpot shows it (`Object.wait0`, `Thread.sleepNanos0`, `Unsafe.park`; so
  does `Thread.getStackTrace` on another thread). `findMonitorDeadlockedThreads`
  and `findDeadlockedThreads` find cycles of threads blocked on monitors and
  parked on `ReentrantLock`s and the like. Taking a lock costs what it did:
  a dump asking for locked monitors or synchronizers finds them by walking
  the heap, as HotSpot finds synchronizers (`test/java/ThreadInfoCheck.java`).
- `Thread.getStackTrace()` on another thread, and `Thread.getAllStackTraces()`,
  give that thread's frames, line numbers included, where they were empty
  (or, for `getStackTrace`, an `UnsatisfiedLinkError`). A thread waiting in
  `sleep`, `wait`, `park`, a contended monitor or blocking I/O reads as on
  the JVM, but for the native frame on top (`test/java/OtherStackCheck.java`).

#### Reflection and classes

- `Class.getDeclaredClasses` and `getClasses` list a class's member classes,
  in the JVM's order, where they gave an empty array
  (`test/java/DeclaredClassesCheck.java`).
- A lambda's class lists the interface method it implements, so
  `getDeclaredMethods` and `getMethod` find it and `Method.invoke` runs it,
  as on the JVM. The list was empty (`test/java/LambdaReflectCheck.java`).
- A JDK class file found as a resource has the JVM's `jrt:` URL, from
  `getResource` and `getResources` through any loader, where it had none.
  Byte Buddy's injection strategy needed it (`test/java/JrtResourceCheck.java`).

#### Method handles and VarHandles

- The `MethodHandles` loop builders work: `loop`, `whileLoop`, `doWhileLoop`,
  both `countedLoop`s and `iteratedLoop`, with the JDK's own checks and
  texts. They failed with an `AbstractMethodError` for `MethodHandle.rebind`
  (`test/java/LoopHandleCheck.java`).
- `MethodHandle.asSpreader` and `asCollector` take a position, so
  `InvocationHandler.invokeDefault`, which spreads at position 1, works.
- `Lookup.bind`, `findVirtual` on `MethodHandle`'s `invoke` and `invokeExact`
  or on a `VarHandle` access mode, and `MethodHandles.varHandleInvoker` and
  `varHandleExactInvoker` work, with the JDK's texts. They failed with an
  `IllegalAccessException`, a `NoSuchMethodException`, an `InternalError`
  or a `NoClassDefFoundError`. A method lookup that finds nothing names the
  method by its type, `nope()int`, as HotSpot does
  (`test/java/InvokerCheck.java`).
- `MethodHandles.byteBufferViewVarHandle` works, every view type and access
  mode, over heap, direct, sliced and read-only buffers, with the JDK's own
  bounds, alignment and read-only checks. Its handles threw
  `UnsupportedOperationException` (`test/java/ByteBufferViewCheck.java`).

#### Libraries

- `examples/hn` colours its output on a terminal with fansi, a Scala
  library (`--color auto|always|never`, `NO_COLOR`), so it runs Kotlin, Java
  and Scala code in one jolt process. A `--single` file's first run now
  deletes the same app's other unpacked copies that no run touched for a
  week, and every run touches its own.
- `examples/hn`, a standalone jolt project: the Hacker News front page in
  the terminal, fetched with OkHttp (Kotlin) and read with jsoup (Java), with
  tasks to run, test and pack it (`jolt hn`, or `jolt run`, `test`, `dist`
  inside it). `jolt bundle --single FILE` writes a bundle as one executable
  file that unpacks itself under `~/.cache/champaca/single` on its first run;
  `examples/hn`'s is 80.8 MB and runs with no JDK installed. Guide page:
  `docs/guide/a-command-line-tool.md`.
- Bouncy Castle 1.79, Commons Math 3.6.1 and Lucene 10.0.0 join the
  libraries `jolt libs` checks against the JVM, making twenty-three: a
  signed jar as a JCE provider, numerics, and an index searched through
  memory-mapped files (`test/libs/Bcp.java`, `Cmath.java`, `Luc.java`, the
  same on macOS and Linux).
- Netty 4.1.115, Log4j 2.24.3 and Jackson's XML module 2.18.1 over
  Woodstox join the libraries `jolt libs` checks against the JVM, making
  twenty: an NIO event loop with an echo server and pooled direct buffers,
  plugin-based logging, and XML through StAX (`test/libs/Nty.java`,
  `L4j.java`, `Jxml.java`, the same on macOS and Linux).
- Joda-Time 2.13.0, Guice 7.0.0, Kryo 5.6.2 and commons-compress 1.27.1
  join the libraries `jolt libs` checks against the JVM, making seventeen:
  time zones from a jar's own data, dependency injection, serialization
  through `Unsafe` and Objenesis, and archives (`test/libs/Joda.java`,
  `Guic.java`, `Kry.java`, `Comp.java`, the same on macOS and Linux).
- picocli 4.7.6, the H2 database 2.3.232 and Byte Buddy 1.17.5 join the
  libraries `jolt libs` checks against the JVM, making twelve
  (`test/libs/Pico.java`, `test/libs/H2.java`, `test/libs/Buddy.java`).

### Changed

Behavior that now follows the JVM where champaca did something else, which a
program may notice, and changes to the tasks.

- A save to the startup cache deletes the generations (`extra-<n>.so`) no
  run has loaded from for a week, the way the library cache's files and old
  key directories already go. The first unit a process loads from a
  generation marks the file as used. The same save also deletes week-old
  temp files a crashed save left and `extras-*.dat` files the current index
  doesn't name (#265). A cache `jolt test` filled held 335 generations
  (99.8 MB), and 328 of them (99.7 MB) were still referenced, so compacting
  them would have freed almost nothing. A class whose code was deleted
  compiles again on its next use, and that run's save caches it, even when
  another process deletes the file between the check and the first open.
  When `extras.idx` exists but its data file's name can't be read, every
  data file stays. Checked by the cache-prune row of `jolt test`
  (test/cacheprune), which ages a cache's files by hand and deletes a
  generation that classes still use.
- Pull requests get an advisory review from CodeRabbit, set up in
  `.coderabbit.yaml`. It doesn't edit pull request descriptions or push
  commits, and main still requires only `ci ok`.
- The startup cache key names the jolt build by `jolt.host/build-id` (jolt
  0.8.29) where it used the version string alone. A release and a source build
  of one tag, or two builds of one dirty commit, no longer share a cache and
  load each other's compiled code. An older jolt still keys on
  `*jolt-version*`.
- The startup cache's extras lock is an OS file lock on `extras.lock`
  (FileChannel, jolt 0.8.29), where it was a directory with an owner token
  that a waiting save stole after a minute. The system drops the lock when
  its process dies, so a crashed save no longer makes the saves after it skip
  for a minute, and a save that runs long can't have its lock taken. On an
  older jolt saves go ahead unlocked.
- The startup cache's `state.img` holds only the classes `boot.so` registers.
  The class entries that later programs add live in `extras.idx` and an
  `extras-<stamp>.dat` beside it, and a run reads one when it first needs the
  class, where it used to read every entry any program had left. After a full
  `jolt test` (8,613 entries in the extras) a warm `Hello` read `state.img` in
  12 ms where it took 105 ms, and finished in 267 ms against 334 ms (load
  average near 26). On a cache only `Hello` had filled it took 228 ms against
  220 ms. Saves merge into the extras under a lock, so programs that exit at
  the same time keep each other's entries. A cache made before this change
  has a different key and is rebuilt. `examples/extras.clj` and the
  `tiered-fails` cases in `jolt test` check it.
- A foreign call whose stack arguments Chez Scheme 10.4.1 would put in the
  wrong place is made, not refused, when jolt says its Chez places them
  right (`jolt.ffi/stack-args-correct?`, a jolt with Chez patches 0006/0007
  or a Chez with the upstream fix). Asked once, on the first such signature;
  a jolt that answers false, can't tell or is older keeps the refusals.
- `sun.misc.Unsafe` warns as on JDK 25: a library that touches memory through
  it (Guava, Kryo) prints the JDK's deprecation warning on stderr, the same
  text as HotSpot's, where champaca set `sun.misc.unsafe.memory.access` to
  `allow` and nothing could change it. `-Dsun.misc.unsafe.memory.access=allow`
  turns the warning off and `deny` makes the call throw, as on the JVM.
- An annotation is a `java.lang.reflect.Proxy` over the JDK's
  `AnnotationInvocationHandler`, as on the JVM, where champaca generated a
  class of its own for it: `Proxy.isProxyClass` is true for it and a failed
  cast names the proxy class as HotSpot does. Spring Boot's start time is
  unchanged, cold and warm.
- A lambda's class is one per call site, as on the JVM: a hidden class
  named `Caller$$Lambda/0x...` in its caller's package, module and loader,
  its caller's nestmate, where every call site with the same interface
  shared one `champaca.$$Lambda$...` class in the boot loader's unnamed
  module (`test/java/LambdaSiteCheck.java`). Warm starts and memory are
  unchanged on a Quarkus fast-jar.
- A lambda's class name holds `$$Lambda`, as the JVM's do, so a framework
  that tells lambdas by it (Spring's `ClassUtils.isLambdaClass`) does here
  too: `champaca.$$Lambda$...`, was `champaca.Lambda$...`.
- VarHandle combinators screen their filters for checked exceptions as the
  JDK does: a direct handle declaring one is refused with the JDK's
  `IllegalArgumentException`, and a checked exception from any other filter
  becomes `IllegalStateException`, except under `filterCoordinates`
  (`test/java/VarHandleFilterCheck.java`).
- `MethodHandles.Lookup`'s `find*`, `unreflect*` and `findVarHandle` check
  access as the JVM does, with its `IllegalAccessException` texts, where any
  lookup reached any member: a private member of another class, a package
  member from outside, a public lookup on a non-public class and `findSpecial`
  for another class are refused, and a protected method from another package
  takes the lookup class as its receiver (`test/java/LookupAccessCheck.java`).
- `Field.get`, `Field.set` and the typed accessors check access as the JVM
  does when the field wasn't made accessible, with the JDK's
  `IllegalAccessException` text: a private field of another class is refused,
  and a protected one only a subclass may reach, on its own kind of object.
  They used to read and write any field (`test/java/FieldAccessCheck.java`).
- `-jar` applies the main jar's `Add-Opens`, `Add-Exports` and
  `Enable-Native-Access` manifest attributes, as the `java` launcher does,
  where they were ignored: a Quarkus fast-jar logged an
  `IllegalAccessError` from its thread pool at shutdown (`test/jarmain`).
- `native.encoding`, `sun.jnu.encoding` and the console streams' encodings
  come from the locale's codeset (`nl_langinfo`) as the JDK's launcher reads
  them, where they were always UTF-8. With no locale set, Linux gets
  `ANSI_X3.4-1968` and `System.out` writes `?` for what ASCII can't hold, as
  HotSpot does; macOS keeps UTF-8 unless `LANG` or `LC_*` names another
  codeset (`test/encoding`, recorded from HotSpot on both systems).
- Two of the socket layer's platform answers now match HotSpot 25.0.2's: a
  socket's write side isn't shut before close on macOS, and IPv6 options
  apply to an IPv6 socket bound to an IPv4 address on Linux.
- A class of your own in a package named `champaca.something` has its frames
  in stack traces and is the caller `MethodHandles.lookup()`, `Class.forName`
  and the other caller-sensitive methods see. Only champaca's generated
  classes, in the package `champaca` itself, are left out.
- The repo's tasks run on jolt: `jolt test`, `jolt battery`, `jolt linux` and the
  rest, from the same `bb.edn`, so babashka is no longer needed. The pinned jolt
  is built by `tools/build-jolt.sh`, which needs only git and make, and the
  Linux image and CI use it.
- The jolt that `jolt test` and the other tasks build is the v0.8.27 tag,
  the first release with `jolt.ffi/stack-args-correct?`, and running the
  tasks under jolt needs 0.8.26 or later, for `System/mapLibraryName`;
  champaca still needs jolt 0.8.24 or later. On 0.8.27's release binary the
  foreign calls an unpatched Chez misplaces are made with HotSpot's values.

### Fixed

- On jolt 0.8.31, a Java program's deep recursion ended the process with
  jolt's "stack limit ... was exceeded" error instead of throwing
  `StackOverflowError` to the program's own handler. jolt 0.8.31 renamed its
  throwable record from `jolt-ex-info-record-v2` to `-v3`, and
  `jolt-stack-overflow?` in runtime.ss matched only the old name. It now
  accepts both. StackOverflowCheck caught it.
- `CHAMPACA_PROF` charged a garbage collection to whichever phase it
  interrupted, so a phase's time moved by 20 ms or more when an unrelated
  change shifted where a collection landed. After the tiered class table,
  a warm `Hello` showed `cache-load-unit` at 27 ms where the unit loads
  themselves took 4 ms (#264). Each phase now leaves out the collections
  inside it, and a `gc` line reports every collection over the same span
  as `wall`.
  Checked by timing `Hello` on a cache `jolt test` filled, on the commits
  before and after the tiered class table.
- A `getstatic` or `putstatic` through a class that inherits a field of that
  name from both an interface and a superclass found the superclass's, where
  the JVM searches the class's interfaces first (JVMS 5.4.3.2), and it
  initialized the wrong class. javac refuses such a read, but a class
  compiled before one of the two fields existed can hold one
  (`test/java/FieldOrderCheck.java`).
- A pattern switch whose case label is a dynamic constant javac doesn't
  make, such as one `ConstantBootstraps.invoke` computes, failed to
  translate. Such a site now runs the JDK's own `SwitchBootstraps`, as
  primitive patterns already did (`test/java/CondyLabelCheck.java`).
- A class path resource whose name starts like a URL scheme with no protocol
  handler (`a:b.txt`), or `jar:` without `!/`, was found where the JVM finds
  nothing: its class path loader makes the resource's URL from the name and
  refuses one it can't parse. A colon after a `/` or a leading digit is found
  as before, and its URL now keeps the `:` as the JDK's does, where champaca
  wrote `%3a` (`test/java/ColonResourceCheck.java`).
- A method restored from the library cache could name a call site's lambda
  class this run never made, and threw `NoClassDefFoundError` (seen in
  Scala's `LazyList$.<clinit>`, reached through fansi). The class's
  dependency on a lambda whose caller sits in a classpath package was
  recorded as a JDK class outside `java.base`, which every run accepts; it
  is now `:present`, as champaca's other synthetic classes are, so the
  method is restored only when the lambda is in the table, and compiled
  again otherwise. `examples/library-cache.clj` is new.
- An array too large to make is `OutOfMemoryError` with HotSpot's messages
  (`Requested array size exceeds VM limit` above `Integer.MAX_VALUE - 2`,
  `Java heap space` when there is no room), from `new`, multi-dimensional
  `new`, `Array.newInstance` and the library, in HotSpot's order of checks.
  A heap filled by many small objects is `OutOfMemoryError` too, which the
  program can catch and go on from. Both ended the process with a Scheme
  error. `Runtime.maxMemory` reports jolt's heap ceiling, and the
  OperatingSystem bean reports physical memory.
- Classes of the same name from different class loaders: a loader of the
  program's own defining a name another loader, the class path or the JDK
  has gets a class of its own, named `<name>/0L<k>` inside and `<name>` to
  Java, and its classes' references resolve through it. It was a
  `LinkageError` (one class table), so ABCL couldn't boot, a second Groovy
  shell couldn't run, and a child-first loader's class saw the class path's
  copies (`test/aaa/siblingloaders.java`, `test/aaa/childfirst.java`, the
  ABCL row of `jolt libs`).
- `System.exit` called from a thread other than main saves the startup
  cache before the process ends, as main's return does. It ended the process
  from that thread with nothing saved, so a program exiting that way, ABCL
  among them (its Lisp runs in an interpreter thread), was cold on every run
  (`test/exitsave`).
- An `invokedynamic` whose bootstrap is a program's own method named like a
  JDK bootstrap champaca compiles (`bootstrap`, `metafactory`,
  `altMetafactory`, `makeConcatWithConstants`) runs it, where champaca took
  it for the JDK's by its name alone: every Groovy script died with "record
  op with irritant invoke", Groovy's `IndyInterface.bootstrap` compiled as
  a record's `ObjectMethods` (`test/java/IndyCheck.java`).
- `FileSystems.newFileSystem(jrt:/, {java.home: H})` with this JDK's own
  home reads the image champaca runs on, where it failed with a duplicate
  class definition for `JrtFileSystemProvider`: the JDK loads H's
  `jrt-fs.jar` through a loader of its own. The Kotlin compiler opens its
  JDK that way, and now compiles on champaca to the same class files as on
  HotSpot (`test/java/JrtCheck.java`).
- A class path entry that's a jar champaca can't open, one that isn't
  there or a file that isn't a zip, is skipped as the JDK skips it, instead
  of ending the run with `NoSuchFileException`; `java.class.path` still
  lists it (the `cp-option` launcher row).
- A class generated at run time, defined with no code source location as
  `ClassLoader.defineClass(name, b, off, len)` gives, keeps line numbers in
  its frames, so a Clojure REPL's errors read `(REPL:1)` as on HotSpot, not
  `(REPL:-1)`. Such classes have a library cache file of their own
  (`test/java/GeneratedLinesCheck.java`).
- A program ended by SIGTERM, SIGINT or SIGHUP runs its shutdown hooks and
  exits with 128 plus the signal, as on HotSpot, and the startup cache is
  saved: a server such as a Spring Boot app stopped with `kill` died on the
  spot, ran no hook and never came back warm (`test/signal`). Spring
  PetClinic, which serves the same pages as on HotSpot, now starts warm
  after it has been stopped once.
- A static field that champaca's own runtime reads (`ValueLayout.JAVA_INT`
  for a downcall's captured `errno`) keeps its value on a warm run. The
  module-graph archive's walk over static fields gave one whose class hadn't
  registered yet a label of its own, the class's code was compiled against
  it, and the next run read the field as unset: `captureCallState` threw a
  `NullPointerException` on every warm run from a fresh cache
  (`test/java/CaptureStateCheck.java`, run cold then warm by `jolt test`).
- A class on the class path in a package one of the JDK's modules owns no
  longer replaces the JDK's class or adds one to the package: an old jar
  carrying `javax.xml` classes gets `java.xml`'s, and a class the JDK doesn't
  have there isn't found, as on the JVM. A package outside the boot layer is
  still the class path's (`test/java/ShadowCheck.java`).
- `Thread.getState()` says what a thread waits for, as on the JVM:
  `TIMED_WAITING` while it sleeps, `WAITING` or `TIMED_WAITING` in
  `Object.wait` and `LockSupport.park`, `BLOCKED` while it waits to enter a
  monitor. It said `RUNNABLE` for all of them.
- A local record's `toString` starts with its simple name, `Local[x=1]`,
  where it gave javac's binary suffix, `1Local[x=1]`
  (`test/java/RecordCheck.java`).
- A class, method or field name holding `|` or `\` runs, as the JVM allows
  and Scala and Kotlin emit. Codegen bar-quoted every name as a Scheme
  symbol, and Chez reads no escape between bars, so such a class failed to
  load (`test/java/OddNameCheck.java`).
- `MethodHandles.explicitCastArguments` converts as the JVM's does. It
  converted as `asType` does, so narrowing gave garbage or an
  `ArrayIndexOutOfBoundsException`, a null threw instead of becoming zero,
  and a cast to an interface was checked (`test/java/ExplicitCastCheck.java`).
- `Package.getPackage(String)`, `Package.getPackages()` and the application
  loader's `getDefinedPackage` and `getDefinedPackages` find a package of
  your class path as soon as one of its classes has loaded, as on the JVM,
  where they found it only after something had asked one of its classes for
  its package (`test/java/PackageCheck.java`).
- A resource in a module on the module path had the class path's URL form
  (`jar:file:/...!/name`, percent-encoded, a directory without its `/`
  when asked without one). It has the module reader's now:
  `jar:file:///...!/` and the jar entry's own name, a directory ending in
  `/` in a jar or an exploded module (`test/modpath` urls).
- A class's `Package` is the one its class loader defines, so the
  application loader's `getDefinedPackage`, `getDefinedPackages` and
  `Package.getPackage` find your packages, and a `URLClassLoader`'s class
  reports the package it defined from its jar's manifest
  (`test/java/PackageCheck.java`).
- A stack frame from an application module printed without its module
  (`app@1.0/app.Main.main(Main.java:5)` on the JVM), and every frame's
  `getModuleVersion()` and `getClassLoaderName()` answered null. They're
  filled from the class's module and loader as HotSpot fills them, and
  `StackTraceElement` decides what prints (`test/modpath` frames).

### Performance

- `CharSequence.charAt`, `length` and `isEmpty` on a String receiver run in
  line, as the same calls on `String` already did. `java.util.regex` and
  Spring Boot's launcher call them this way. Summing a 110-character String
  through `CharSequence` takes 0.73 µs instead of 2.0, and a regex `find`
  on it 4.9 µs instead of 7.5. A warm PetClinic start was faster in six
  of six alternating pairs, medians 15.02 and 14.34 s. `CharSequenceCheck`
  covers String, other receivers and null at one call site against the
  JVM.
- `Arrays.hashCode(byte[])` and `String.hashCode` hash four bytes a step,
  and `String.indexOf(char)` tests four bytes a step. On a 151-character
  string, hashing takes 86 ns instead of 245 and an `indexOf` that doesn't
  match 77 instead of 107. A warm PetClinic start didn't measurably change.
  `ByteLoopCheck` covers both against the JVM.
- A lambda or method reference finds its class once per call site and keeps
  it, where every evaluation looked the class up by name. Creating a
  capturing lambda and a method reference takes 40 ns instead of 205, and a
  warm PetClinic's median start over six runs went from 14.48 to 14.16 s.
  The whole suite covers it: every lambda in the Java tests goes through
  the new form.
- A `byte[]` or `boolean[]` keeps its elements in a bytevector, a byte each,
  where every array was a vector of eight-byte words. String comparison,
  concatenation and copies use Chez's bytevector operations: `String.equals`
  on 95 characters takes 22 ns instead of 83, a 4 KB `Arrays.copyOfRange`
  365 instead of 4670, and a warm PetClinic starts about 1.5 s sooner. A
  large `byte[]` is checked against the heap's limit at its real size.
  (`ByteArrayCheck`)
- `String.compareTo`, `Arrays.equals` and `mismatch` over primitive arrays,
  `MemorySegment` and `ByteBuffer` mismatch, and `String.indexOf(String)`
  run as Scheme loops, as HotSpot intrinsifies them: `compareTo` on 95
  characters takes 180 ns instead of 2850, `Arrays.equals` on 64 bytes 110
  instead of 810. PetClinic's warm loader phase fell 8% in an alternating pair. (`MismatchCheck`)
- A class restored from the library cache no longer keeps its packed entry in the library cache's table as well as in the class table. A dropped entry is remembered by a fingerprint (CRC-32 and length) for the save's merge. PetClinic holds 931 MB live after startup instead of 960. `jolt heap` collects through jolt's full collection, which waits for a server's other threads; Chez's `collect` refused while one ran.
- `BufferedReader.readLine` reads 73 to 85 MB/s, up from 52.
  `StringUTF16.compress`, `StringLatin1.inflate` and
  `StringCoding.countPositives`, which HotSpot intrinsifies, are Scheme
  loops with one range check (`strings.ss`). Out of range or given a null
  array, they follow the Java loop's order and throw HotSpot's exception
  (StringDecodeCheck)

- Files, sockets and zlib move bytes between native memory and a `byte[]`
  four at a time after one bounds check (1.2 ns a byte, was 2.8), and a file
  read or write moves up to 64 KB per system call (was 4 KB).
  `FileInputStream.read` went from 236 to about 740 MB/s, writes from 311 to
  about 680, `Files.readAllBytes` from 147 to about 235
  (`test/java/FileChunkCheck.java`).
- The jolt API keeps each instance field it found, per class and field name,
  where `get-field` and `set-field!` walked the class's fields and built the
  slot's key string on every call. The Scheme side of a `get-field` went
  from 161 to 14 ns.
- The jolt API keeps each static field it found, per class-name string and
  field name, where `get-static` and `set-static!` searched for it by name
  on every call, and `invoke-static`'s cached call site keeps its class's
  record for the initialization check. `get-static` went from 1,121 to
  395 ns, `invoke-static` from 1,033 to 780 ns.
- The jolt API's calls run their lock and their exception handling in line
  (`java-call`) instead of in two closures, and `invoke`, `invoke-static`
  and `construct` take up to three arguments without `apply` over a lazy
  `map`. `invoke` went from 1,272 to 552 ns, `invoke-static` from 1,902 to
  1,033 ns.
- The jolt API resolves the Scheme procedures it calls on every crossing
  (the lock, `dyn-invoke` and the rest) once and keeps them, where
  `jolt.scheme/call` looked each name up on every call, three or four times
  per call. `invoke` went from 2,791 to 1,272 ns, `get-field` from 2,229 to
  663 ns.
- `Arrays.fill` runs at the call site: a whole array is one `vector-fill!`
  and a range one loop of unchecked stores, with a reference array's value
  checked once. A null array, a bad range or a value the array can't hold
  goes to the JDK's method, so its exception and frames are unchanged.
  Filling an `int[1024]` went from 1,422 to 557 ns and an `Object[1024]`
  from 3,570 to 1,612 ns. `ArrayFillCheck` is new.
- `Class.forName` keeps what it worked out for a `String` it was given:
  the converted and checked name and, through a built-in loader, the class
  found, and each class keeps whether each built-in loader sees it once the
  boot layer is built. The native went from 935 to 165 ns and `Class.forName`
  from 1,400 to 840 ns. A failed lookup and a bad name aren't kept, so a
  class defined later is found. `ForNameCacheCheck` is new.
- Reflective calls. A `Method` or `Constructor` object works out its class,
  descriptor and procedure on its first call and keeps them, where every
  call found the member's fields by name, parsed the descriptor and interned
  the procedure's name; boxing and unboxing a primitive interned their
  method names on every call too, and `getCallerClass`, which every
  access-checked call runs, now reads class names alone from the stack.
  `Constructor.newInstance()` went from 1,540 to 539 ns and
  `Method.invoke()` from 1,925 to 691 ns, 165 and 234 ns after
  `setAccessible(true)`. `ReflectCacheCheck` is new.
- Finding a class without its name. `getClass()` answers an object's
  class record, and an array's from a table per element type, where it
  hashed the class's name back into the class table: 48.3 to 6.6 ns on an
  object, 70.6 to 9.9 ns on an array. `Reflection.getCallerClass` walks
  the stack only until it has the caller, where it named every frame of
  the stack first; `Class.forName` ten frames deep went from 4.4 to 1.7
  us. A stack walk keys each frame's parse by its code name's object, and
  `Class.forName` takes a class already in the table without a guard.
  `GetClassCheck` is new.
- An `ldc` of a class or a string keeps what it resolved in its site's
  inline-cache cell, as the JVM keeps a resolved constant: each run of the
  instruction hashed the class's name into the class table, or the
  literal's text into the intern table. `Foo.class` in a loop went from
  180.0 to 2.9 ns and a string literal from 45.9 to 2.8 ns. `LdcCheck` is
  new, and `LinkCheck` runs a failing `ldc` twice.
- `instanceof` and `checkcast` on an array remember their answers per
  array type, keyed by its interned element descriptor, as an object's class
  already did. A miss built the array's class name and took substrings of it
  on every test. An array `instanceof` went from 147.9 to 9.4 ns and a
  clone of an `Object[]` with its cast from 267.5 to 53.2 ns. Clojure's
  `PersistentHashMap.cloneAndSet` and `ArraySeq.<init>` spent at least 5% of
  a profiled run from source there. `ArrayTypeCheck` is new.
- An object's identity hash lives in its own record, in the field that
  holds its monitor, and moves into the monitor when the object is first
  locked. It was kept in a weak table for every object. `new Object()` and
  its `hashCode()` went from 61.0 to 11.3 ns (HotSpot 65.2). Arrays still
  keep theirs in the table. `IdentityHashCheck` is new.
- Subtype questions outside type-test sites (`Class.isInstance`,
  `Class.isAssignableFrom`, method handle checks) are one lookup in a set of
  every name a class answers to, built once per class from its supertypes'
  sets, where they walked the hierarchy comparing names. Eight million
  `isAssignableFrom` calls went from 10.0 s to 0.23 s and as many
  `isInstance` calls from 9.7 s to 0.16 s. `InstanceMemoCheck` compares
  both, and `instanceof` and `checkcast`, with HotSpot's answers.
- Entering a `try` block no longer sets up a `dynamic-wind`: `jtry` pops
  its handler itself when its continuation returns, with the body's value
  or with a caught exception's thunk. A `try` block with a call went from
  26.0 to 19.0 ns and a `synchronized` block from 44.0 to 35.8 ns.
  `TryCheck` gains a throw after an inner region caught and catches inside a
  lambda the JDK calls.
- Allocation, boxing and range checks. `new` no longer calls a constructor
  closure and a by-name `vector-copy` (12.5 to 7.6 ns with a constructor),
  which reaches everything that allocates: `HashMap.put` 92.6 to 65.9 ns,
  `substring` 173.7 to 82.8 ns. `Integer.valueOf` and the other boxes'
  `valueOf`, `Objects.checkIndex` and its relatives and `requireNonNull` are
  done at the call site, the method itself called for a cached box or a
  failed check. A call site that sees many receiver classes finds a class's
  method in two probes (interface calls over eight classes: 204 to 106 ms).
  `RangeCheckCheck`, `BoxCheck` and `PolyCallCheck` check the results
  against HotSpot's.
- String and array basics. `String.charAt`, `length` and `isEmpty` are done at
  the call site (an index out of range still goes to the JDK's method, for
  its exception): a `charAt` loop went from 17.2 to 6.4 ns an iteration.
  `"hello" + i` went from 372 to 78 ns: the recipe is parsed at translation
  and the number's digits are written straight into the result.
  `System.arraycopy` and `clone` use Chez's bulk vector copies (1024 bytes:
  2825 to 693 ns), and the loops behind `String.equals`, `indexOf(char)` and
  `hashCode` read unchecked after their range check (`equals` on 1000
  chars: 2133 to 516 ns). `StringOpsCheck`, `ConcatCheck` and
  `ArrayMoveCheck` check the results against HotSpot's.
- A type test at a site that sees many classes no longer walks the class
  hierarchy each time. An `instanceof` or cast site keeps the last class it
  saw, and when another class arrived the answer came from comparing class
  names up the superclasses and every interface. Each class now remembers
  its answers, so a repeat is two table probes. A loop of `instanceof` tests
  over eight classes went from 5.3 s to 0.19 s (12 million tests; HotSpot
  16 ms), and Clojure loading five libraries from source, warm, from 25 s to
  10 s. Peak memory on that Clojure run rose from 945 to 1037 MB.
  `InstanceMemoCheck` checks the answers stay the same pass after pass.
- The startup cache archives the module graph, as HotSpot's class data
  sharing does. A cold boot lets the JDK's own `ModuleBootstrap` build its
  `ArchivedModuleGraph` and writes that object graph to the cache; a warm
  boot rebuilds it in under 4 ms, and the JDK then skips the generated
  `SystemModules$default` and the module resolution. That class runs once,
  interpreted, when the archive is built, instead of being compiled: a cold
  `Hello` went from 5.3 s to 4.4 s, a warm one is unchanged.
- A method over 4,000 bytes of bytecode does its array accesses outside
  loops through calls instead of inline checks, which made the JDK's locale
  tables slow to compile: on a cache holding only the boot a first
  `String.format` took 5.2 s instead of 12.0 s.
- `Field.get` and `Field.set` take about a third of the time they did, 0.4 µs
  a call from 1.3 µs on a public instance field.
- A process keeps the parsed class files of its 256 most recently used
  classes rather than all of them, parsing any other again when more of its
  methods compile: Jackson's probe's live heap after `main` went from 292 to
  263 MB at the same speed (`CHAMPACA_PARSED_LIMIT` sets the number).

### Internal

Refactors and licensing work with no change in behavior.

- CI's battery lanes that run the libraries cache `~/.m2/repository`, keyed on `test/libs/libs.edn`, so `jolt libs:fetch` goes to Maven Central only when a pinned jar changes, and it retries a failed download six times, backing off, instead of twice. Fetching every jar on every run, two runs of #279 on 2026-12-09 failed when Central answered HTTP 429.
- CI's metrics job caches `~/.m2/repository` and `~/.jolt/gitlibs`, keyed on `deps.edn`, so it doesn't fetch jolt-metrics' Maven dependencies on every run. Two runs on 2026-11-22 (#257 and #258) failed there because Maven Central answered HTTP 429, and both passed on a rerun.
- codegen's `entry-defs` builds each guarded entry's handler clauses in `entry-clauses`, which leaves `codegen.clj` with 10 jolt-metrics warnings, down from 11. A cache-off trace of ten test programs, each under the default settings, `CHAMPACA_BT=1` and `CHAMPACA_LINES=all`, gave 40,917 methods, each with the text a run before the change gave it.
- `objects.ss` goes from 6 jolt-metrics warnings to 5. `find-class` is its one table lookup, with a miss going to `find-class-slow`. `package-private-selection` finds the classes between the receiver's and the method's in `classes-below` and tests each override in `overrides-anchor?`, and `init-default-interfaces` asks `declares-default?`. Warm `Hello` starts are level with main (means of six interleaved pairs, 0.570 against 0.583 s, on fresh caches).
- `natives.ss` goes from 7 jolt-metrics warnings to 6. `arraycopy-elements!` builds its ArrayStoreException text in `arraycopy-element-fail`, outside the per-element loop, `valid-class-name?` checks an array descriptor in `valid-array-name?`, and `cn-bytes->units` decodes two- and three-byte sequences in `cn-utf8-2` and `cn-utf8-3`. The `arraycopy-*` procedures keep their five and seven parameters, since the arrays and offsets are `System.arraycopy`'s own and bundling them would allocate on every copy.
- `handles.ss` goes from 16 jolt-metrics warnings to 14. `adapt` unboxes through `adapt-unbox` and narrows a reference through `adapt-ref-cast`, the way `explicit-adapt` already splits its work. `resolve-once` keeps its fast path as it was, since every `invokedynamic` call goes through it, and its first resolution, where threads can race, is `resolve-first` and `keep-or-raise`, with the step that rethrows a kept failure written once instead of three times. `indy-link` runs the bootstrap in `bootstrap-call-site` and checks the result in `check-call-site-type!`.
- `dynamic.ss` goes from 29 jolt-metrics warnings to 24. The proxy handler converts its arguments in one helper where it repeated the expression twice, and names the default-method call. `arg-key` keys integers and vectors in helpers of their own. `overridable-methods` names its access-flag masks and walks the superclass chain and then the interfaces as two lists, and the breadth-first interface walk it shares with `sam-of` is one function now. `find-static-field` reads a class's own field in a helper, and `class-file-bytes` moves its two byte encoders to top level. The flat type dispatches (`fit`, `fit-integer`, `wrap-jolt-arg`, `defined-prim-result`) and the five- and six-parameter procedures stay as they are, since a table or an argument record would read worse.
- `runtime.ss` and `natives.ss` are each split in three, along their existing sections. `runtime.ss` keeps the hooks into jolt and the numbers, and the object model goes to `objects.ss`, then array access, exceptions, `Class` mirrors and the rest to `support.ss`. `natives.ss` keeps `Object`, `System` and `Class`, while strings, `Throwable`, the VM and the system properties go to `vmprops.ss`, and file descriptors, references and the intrinsified methods to `natives-misc.ss`. Each new file loads right after the one it came from, so the runtime reads the same 988 and 934 code lines in the same order. jolt-metrics no longer flags either file as a hotspot (risk 0.79 and 0.77 from 115 and 133 changes) or as too long, but most of that comes from the new files starting with no history. Their 23 function warnings stay as they were, and `codegen.clj` is now the top hotspot at 0.51.
- codegen's top jolt-metrics warnings are gone, 21 in `codegen.clj` down to 11 and 234 in all down to 225. `stack-effect` reads a table of opcodes, an invoke goes to one function per opcode with the call as one map, `method-plan` and `compile-method*` take a context map, and the long-halves and locals analysis (`halves-use?`, `split-locals`, `live-locals`, `param-slots`) moved to `bytecode.clj`, which keeps `codegen.clj` under the 1000-line limit. The Scheme it generates is unchanged: ten test programs, each cache-off under the default settings, `CHAMPACA_BT=1` and `CHAMPACA_LINES=all`, gave 40,895 methods, each with the text a run before the change gave it.
- jolt-metrics moves from main's af4a7c6 to the v0.7.1 tag, its first release with that EDN fix. The gate passes as before, in 18.8 s, with the same 234 warnings and 71 near-duplicate pairs. Reports gain a `:lints` section from the clj-kondo rules v0.7.0 adopted, which the gate doesn't check. It found a redundant `let` in `codegen.clj`'s `compile-method`, now folded into the outer one (the Scheme it generates for a cache-off `Hello` is the same, 932 methods), and a one-argument `str` in `examples/fields.clj`, which is there on purpose so the field name isn't a literal.
- jolt-metrics is pinned at main's af4a7c6, up from commit 3e13e1f by way of v0.5.0 and v0.6.0, for a fix after v0.6.0 that writes Scheme character literals in patterns as EDN. The gate's result and the 234 warnings are the same as before. Reports now list the limits they used, 71 near-duplicate pairs of definitions and the abstraction opportunities, none of which the gate checks. `jolt metrics:gate` runs with `--no-abstractions`, since that pass triples its time (19 s to 62 s).
- The `bench` workflow sets `JOLT_MAX_HEAP=4g`, and a results header names it. Under jolt's default ceiling, a quarter of the runner's 7 GB, champaca's PetClinic answered its first page with OutOfMemoryError, which read as a hung server.
- `champaca.port` moves two parts into namespaces of their own:
  `champaca.port.rules` holds the tables of JDK members and the jolt forms
  that stand for them, and `champaca.port.tidy` holds the pass that makes
  the written Clojure readable. `port.clj` had grown to 974 code lines, close
  to the metrics gate's limit of 1000. `jolt port` writes the same output
  for `PortSample`, `PortOther` and commons-lang 2.4's `StringUtils` before
  and after, and `examples/port.clj` passes.
- CI's nightly lane runs the whole suite with `CHAMPACA_STRUCTURED=1` on
  Linux x86_64 and macOS (`BATTERY_MODES=structured`). A push checks the
  structuring pass on six programs, and the four programs that caught its
  one bug so far weren't among them.
- Issue forms for bug reports and feature requests (with the commit, jolt
  and JDK versions, how champaca is run, the platform and the area), a
  `SECURITY.md` that routes reports to GitHub's private vulnerability
  reporting and names what to keep private (the startup cache, the nREPL
  port, native libraries), and `CONTRIBUTING.md` pointing at both.
- The Scheme runtime's last critical jolt-metrics findings are gone, so
  `jolt metrics:gate` holds `resources/` to none too. The four hot paths
  among them dispatch over `syntax-rules` steps, which expand in place, so
  they lost no speed (concatenation, unaligned buffer access, checked
  arraycopy and segment copies timed against main); three functions over
  the parameter limit take one argument fewer.
- CI runs `jolt metrics:gate` on every push, and `ci ok` needs it: a
  critical jolt-metrics finding outside `resources/`, or unused code that
  `ci/metrics-allow.edn` doesn't list with its reason, fails the run, as
  jolt's own CI does since jolt-lang/jolt#1640. jolt-metrics moves to that
  PR's commit, which found two criticals and four unused names left by
  recent changes; they're split or removed.
- `jolt libs` runs five JVM languages beside the twenty-three libraries:
  Clojure 1.12.4, Groovy 5.0.8, Scala 2.13.18, Kawa 3.1.1 and ABCL 1.9.2, each through its own
  launcher on a probe in `test/libs`, the jars pinned by Maven Central's
  SHA-1s. A `libs.edn` entry's `:run` names the main class and its
  arguments, with no javac step.
- CI's macOS lane runs `jolt ffi:release` on jolt's 0.8.27 release binary:
  it must answer `jolt.ffi/stack-args-correct?` true, and ForeignCheck with
  `-Dchampaca.ffi.strict=true` must make each call an unpatched Chez
  misplaces and return HotSpot's values, where the battery's source-built
  jolt refuses them.
- `jolt test` runs thirteen feature-heavy programs again alone, each on a
  fresh cache of its own, cold then warm, since the suite's shared cache
  hid a bug only a program's own second run showed (#156).
- The largest functions were split into named steps, guided by
  jolt-metrics (`jolt metrics`): codegen's `emit-block`, `compile-method`,
  `decode` and `render-steps`, the launcher's option parsing, the boot,
  `define-class`, the class loading and cache paths, the FFI arrangement
  and upcall stubs, and a few dozen smaller ones. Each split was checked
  against the old code on the same inputs and gives identical results.
- `src/champaca/main.clj`, 3275 lines, is now ten namespaces by job: the
  shared state, the launcher, the class path, the cache directory, linking,
  the library and startup caches, the loader, the JIT, the boot, and `main`,
  which keeps only the command line (112 lines). Each step moved code
  unchanged.
- The largest runtime files were split by job, guided by `jolt metrics`:
  `natives.ss` into `management.ss`, `memory.ss`, `threads.ss`,
  `loaders.ss` and `varhandles.ss`, `files.ss` into `zip.ss` and
  `prefs.ss`, `runtime.ss` into `strings.ss`, `modules.ss`, `units.ss` and
  `launch.ss`, `net.ss` into `netif.ss`, and `codegen.clj` into
  `champaca.cgtext`, `bytecode`, `linkage` and `lambdas`. Code moved
  unchanged; the generated Scheme of 37 programs is identical before and
  after.
- The pieces that followed GPL-version-2-only OpenJDK code were written
  again from HotSpot 25's observed behavior: `src/champaca/npe.clj` (the
  helpful NullPointerException messages, from JEP 358), `class-cast-message`,
  the class name checks behind `Class.forName`, and `encode-path` (resource
  URLs). Each matches HotSpot on its check (NpeCheck, CastCheck,
  ClassNameCheck, ResourceCheck). The class name check now refuses a NUL only
  at the end of a name's segment, as HotSpot does, where it refused one
  anywhere.
