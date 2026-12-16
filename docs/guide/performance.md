# Performance

Three things decide how fast champaca feels. The startup cache sets how long `init!` takes. The call-site cache sets what each `invoke` costs. And the generated code itself sets how fast Java runs once it's going.

All numbers here were measured on macOS arm64 with the jolt pinned in `deps.edn`.

## The startup cache

Booting the JDK means parsing classes, translating their methods to Scheme and compiling them. That's 387 classes and 819 methods before `main` can start, two thirds of them for the module system (below). The first run saves the result under `~/.cache/champaca/<key>/`: the compiled code as a Chez `boot.so` (3.3 MB), the class table as a jolt image, `state.img`, and the archived module graph, `module-graph.img` (0.3 MB). Later runs load these and skip all that work. The runtime's own Scheme (`runtime.ss`, `natives.ss` and the rest) is compiled into the same directory as `runtime.so`, which loads in about 8 ms where compiling the source took about 130 ms on every start.

The code is compiled without Chez's inspector information (variable names and source positions). With it, `boot.so` was 12.1 MB and loaded 40% slower. Procedure names stay, and they're all that `getCallerClass` and a stack frame's method name need. It's also why a JDK frame has no line number.

Measured on an M1 Pro on 2026-11-11 (medians of five runs, load average 5 to 11 from other work). A cold run is quicker than one with the cache off, because only a run that writes the cache archives the module graph, and so it skips compiling `SystemModules$default` ([below](#the-module-systems-share)):

| Program | Cache off | Cold, writing the cache | Warm cache |
|---|---|---|---|
| `Hello` | 4.60 s | 4.31 s | 0.42 s |
| `Streams` | 5.10 s | 4.73 s | 0.45 s |

On 2026-10-28, before the module graph was archived and on an older jolt, it read:

| Program | Cache off | Cold, writing the cache | Warm cache | Warm, after a full `jolt test` |
|---|---|---|---|---|
| `Hello` | 5.9 s | 6.5 s | 0.39 s | 0.46 s |
| `Streams` | 6.6 s | 7.0 s | 0.49 s | 0.52 s |

Before the module system booted, the same table read:

| Program | Cache off | Cold, writing the cache | Warm cache |
|---|---|---|---|
| `Hello` | 1.17 s | 1.53 s | 0.31 s |
| `Streams` | 1.68 s | 2.20 s | 0.47 s |
| `examples/interop.clj` | 1.48 s | 1.82 s | 0.36 s |

The last row timed `jolt -M examples/interop.clj` back when that file printed its results. It's a set of tests today, which `jolt example interop` runs. Each figure is the median of five runs, measured on the same machine right after the version before the last change below, so read them for the comparison more than the absolute values. The module system's boot came later and made every column dearer (see [the module system's share](#the-module-systems-share) below). A cold run is the first after the cache key changes. Without compiling each method once, the cold column read 1.87, 2.65 and 2.28 s, with the other two columns the same. Before the earlier changes, on a busier machine, it read 3.15, 4.79 and 4.29 s.

Half of a cold start once went to writing the cache, and most of that to compiling the class registrations into `boot.so`. Each method stub was its own top-level `define`, several thousand of them, and Chez spends far more on a top-level form than on a quoted list. So one form holding a list defines a class's methods (`define-methods!`). A class's vtable also repeated every inherited entry, about a third of the registration text, and it's registered as changes to its superclass's instead. Together the two took `boot.so` from 6.8 MB to 1.5 MB, which warm starts load whole.

A cold start also evaluated the runtime's source and then compiled it again for the cache. It compiles `runtime.so` first and loads that. Class files parse about twice as fast too, since ASCII constant-pool strings are decoded in Scheme, straight from the byte array.

Each JDK method a cold start compiled was also compiled twice: once to run it, then again from its text when `boot.so` was written, about 200 ms for `Hello`. The JIT compiles such a method to object code once, runs that code and keeps the same bytes, which the cache appends to `boot.so` as they are. Compiling to bytes and loading them costs a bit more than compiling straight into memory, about 290 µs against 225 µs for a method-sized form. So champaca does it only when the bytes will be written: during boot, in a `champaca.main` run, which saves a generation at exit, and after a jolt program's first `save-cache!`. Before that first call a jolt program records the text, which is compiled when `save-cache!` writes it.

### The module system's share

Booting the module system (`System.initPhase2()` and `initPhase3()`, [how it works](how-it-works.md#booting-the-jdk)) loads 181 more classes before `main`: `ModuleBootstrap`, `ModuleDescriptor` and its builders, the class loaders and `URLClassPath`, and `SystemModules$default`, the class jlink generates with the image's module graph. Measured against the version just before it, medians of five alternating rounds on macOS arm64:

| | Before | With the module system |
|---|---|---|
| Warm `Hello` | 0.38 s | 0.45 s |
| Warm `JdkLib` | 0.44 s | 0.50 s |
| Cold `Hello` (new cache key) | 1.7 s | 6.7 s |
| `boot.so` | 1.7 MB | 4.9 MB |
| The cache key directory | 3.4 MB | 6.9 MB |

A warm start pays for loading the extra code (`boot.so` takes 88 ms to load instead of 35) and reading a bigger class table, then about 15 ms running the boot itself. The JVM runs the same boot but archives the result (class data sharing). Run with `-Xshare:off`, it starts 15 ms slower, since it parses classes rather than compiling them. An archived boot layer would win back the 70 ms, and the cold start with it, because the generated `SystemModules$default` would then run once, when the archive is built, instead of being compiled into the cache.

The first half of that is done: the module graph is archived.

A cold boot runs `initPhase2()` with CDS saying it's dumping a static archive. Only `ModuleBootstrap`'s archiving step reads that, so the JDK's own code fills `ArchivedModuleGraph` with the system module finder and the boot layer's configuration. champaca writes that object graph, about 3,000 objects and arrays, to `module-graph.img` in the cache. On a warm start the JDK asks `CDS.initializeFromArchive(ArchivedModuleGraph.class)` for it and champaca rebuilds it in under 4 ms. `ModuleBootstrap` takes the finder and configuration from it, skipping `SystemModules$default` and resolution, so that class runs interpreted the one time it's needed and is never compiled. A cold `Hello` went from 5.27 s to 4.44 s, Chez's share from 2.2 s to 1.2 s. A warm one is unchanged, since running the cached code was already cheap.

The archive keeps identity where the JDK depends on it. Each object's identity hash comes back (a map keyed by `Module`, sets of `ResolvedModule`s). An object a constant also holds (an enum constant, an empty collection, a class loader) comes back as that constant rather than a copy. And `CDS.getRandomSeedForDumping` gives a boot that writes or reads the archive a fixed seed, so `ImmutableCollections`' salt, by which `Set.of` and `Map.of` place their elements, is the one the archived sets were built with. `Set.of` iteration order is therefore the same on every warm run, which the spec allows.

Only the plain boot archives. With a module path, `--add-modules`, `--limit-modules` or a patch, the JDK refuses the archive and resolves as before. A file that doesn't load is deleted and the boot goes on without it. The boot layer itself (the modules and the loaders' package maps, `ArchivedBootLayer`) is still to do.

A run with the cache off still compiles `SystemModules$default`, and before the archive that was most of a cold start's five seconds. Its `moduleDescriptors()` method is 21 KB of straight-line bytecode, 2,000 calls building 70 descriptors, and the Scheme for it is 890 KB.

Chez's expander walks the enclosing bindings for every variable it resolves, so as one nest of 12,000 lets the method took the expander 4.6 s. The translator closes each `let` as soon as its value is dead ([how it works](how-it-works.md#the-shape-of-a-translated-method)), which cut the whole cold boot from 14 s to 9 s. The method's 2,900 inline-cache cells, one `let` variable each, were the expander's other cost, because a `let` of 2,500 bindings slows every variable lookup under it tenfold. So a method over 4,000 bytes of bytecode keeps them in one vector: 9 s to 6.7 s, and the method's expansion from 1.7 s to 0.16 s.

What's left of its 2.8 s is the compiler's back end on a form that size. Replacing the caches with plain calls, dropping the stack-trace markers, or giving the collector a bigger trip (2.7 s to 2.0 s at a 1.4 GB heap) changed little there. Interpreting a cached expanded form instead would cost every warm start 340 ms.

### What's in it, and what isn't

JDK code is cached, with the module graph the boot built (above), and so are classes from jars and directories on the classpath ([below](#classes-from-jars-and-directories)). A classpath class is used from the cache only while its bytes are the ones it was compiled from, so the program you're working on always runs what you last compiled.

When a run compiles JDK methods the cache didn't have, `champaca.main` appends them as a new generation, `extra-<n>.so`, on the way out. That includes a warm start's own boot when it loads classes the cached boot didn't, which a `-D` option can cause. `-Dstdout.encoding=ISO-8859-1` gives `System.out` an encoder no default boot loads, and its class goes into that run's generation like any other. `jolt test` runs that sequence on a cache of its own, with `EncoderCheck` as the program that uses the encoder. From jolt, `(ldk/save-cache!)` does the same; call it before the process exits. It costs almost nothing when there's nothing new.

An installed bundle whose cache can't be written runs on a copy of it in the user's cache, `~/.cache/champaca/bundles/`, which saves as any other does ([app-bundles](app-bundles.md#read-only-bundles)). Any other cache directory that can't be written is read and the save skipped, so a run there keeps nothing it compiled but doesn't fail for it. If such a directory has nothing for the run, or doesn't load, the run goes without a cache and says so in a line on stderr.

A save can also fail otherwise, on a full disk, say. It throws and loses what it would have written, and the classes it held load and compile their methods again in the next run that needs them, a subclass saved later included. That works because `state.img` only lists a class whose registration is in `boot.so` or in a generation, and a later run takes any class it lists for registered. `test/cachesave` runs a failed save, then a good one holding a subclass of a class the first held, then a run using both.

### A training run

A cache fills only as programs happen to run, so the first program that formats a string, makes a `SecureRandom` or asks for the time zone pays to compile that part of the JDK. Those paths are large. `jolt warm` runs a small program once (`tools/warm/Warmup.java`) that touches the paths programs reach early: `SecureRandom`, `UUID`, `MessageDigest`, time zones and date formatting, `String.format` and regular expressions, collections and streams, files, and a thread pool. What it compiles is saved as a generation like any other run's.

The cache is per jolt version, so the task warms the cache of the `jolt` on your `PATH`, the one `jolt -M -m champaca.main` runs. `JOLT=/path/to/jolt jolt warm` warms another, and `CHAMPACA_CACHE_DIR` another directory. The repo's own tasks, `jolt test` and the battery, run a pinned jolt build with a cache of its own. The run leaves out any other `CHAMPACA_*` setting in your environment, since `CHAMPACA_BT` or `CHAMPACA_LINES` would warm a cache under a key ordinary runs never look for. In a cache directory that can't be written, `jolt warm` trains nothing.

On 2026-11-11, on a cache holding only the boot, a program that made a `SecureRandom`, formatted the current time, called `String.format`, sorted a stream and made a `UUID` took 16.0 s. Its first `String.format` took 10.1 s of that (the `Formatter` and the locale data behind it), `SecureRandom` 2.7 s and the time zone 1.9 s. After `jolt warm` (19 s, once) the same program took 0.93 s, each of those steps under 0.11 s. The cache grew from 15 to 17 MB, yet a warm `Hello` started as fast on either cache: 0.58 s on both, medians of eight interleaved runs at a load average near 6. A generation's code loads only when a class from it is first needed ([below](#generations)). A bundle's `--train` run does the same for one program's own paths ([app-bundles](app-bundles.md#the-training-run)).

Most of that first `String.format` was the JDK's locale tables. `sun.text.resources.cldr.FormatData.getContents` builds its table with 2,727 array stores in one method. Each inline store carries Chez's record checks, that the array is an array and then what kind of value goes in, which put 16,362 references to the record types in that method's Scheme. It compiled to 959 KB of code in 5.2 s.

So a method over 4,000 bytes of bytecode, the size above which its inline caches already share one vector, makes its array accesses calls into the runtime (`big-array-ref` and friends in `support.ss`, `test/java/BigMethodArrayCheck.java`), except inside a loop, meaning between a backward jump and its target. That method compiles to 374 KB in 0.8 s. On a cache holding only the boot, the program above took 10.9 s instead of 17.1 s, its `String.format` 5.2 s instead of 12.0 s (at load averages between 11 and 15). Loops stay inline because a big method can be hot: a lexer-shaped loop inside a 7.5 KB method took 117 ms per pass through the calls and takes 51 ms inline.

### Generations

`boot.so` loads whole on every run, since boot needs all of it. A generation doesn't. It's written one unit at a time, each unit being either one class's registration (its vtable and method stubs) or one compiled method body, and `state.img` records where each unit sits. A later run starts with none of them loaded. When something first needs a class from a generation, its unit loads, its superclass and interfaces first. The first call to one of its methods then loads that method's body rather than compiling it again. `CHAMPACA_STATS=1` counts the units a run loaded.

When every run loaded every generation, the cost followed the amount of code. A full `jolt test` from an empty cache leaves 14 generations, and a warm `Hello` on that cache took 0.58 s instead of 0.37 s. Loading lazily, it took 0.42 s and loaded 85 units. Most of the 60 ms left was `state.img`, which then held every class any run had loaded (775 KB against 250 KB, 73 ms to read against 25 ms).

`state.img` is written as one piece of edn text per class. Reading the image builds strings, and an entry is parsed the first time the run touches its class, so boot pays for the classes the program uses rather than for everything the cache has seen. After a full `jolt test` on 2026-10-17 the table held about 1,450 classes in a 1.6 MB image. Decoding the old form took 144 ms and reading the text form takes 35 ms, and a warm `Hello` on that cache went from 0.43 s to 0.34 s (medians of nine interleaved runs). A save keeps the text of every entry the run never parsed, so rewriting the image doesn't re-print the whole table either.

The image kept growing with every program that ran against the cache, and a run pays to read all of it. After a full `jolt test` on 2026-11-23 it was 7.6 MB, and a warm `Hello` spent 105 ms reading it (median of five runs, load average near 26), against 11 ms on a cache that only `Hello` had filled. So `state.img` now holds only the classes `boot.so` registers, about 500 of them, and what later programs add goes in `extras.idx` and `extras-<stamp>.dat` beside it. The index is sorted by class name, and a run reads it into memory and searches it in place, without parsing anything. A class that isn't in the table is looked up there when something first asks for it, and its entry is read from the data file, inflated and thawed like a `state.img` entry. On that full-test cache (8,613 entries in the extras, a 548 KB index) a warm `Hello` read `state.img` in 12 ms and opened the index in 2 ms, and finished in 267 ms where the old layout took 334 ms. A fresh cache gained nothing: 228 ms against 220 ms, five interleaved runs each, load near 23. The whole gain is 67 ms rather than the 92 ms the read saved, mostly because a garbage collection of about 22 ms that used to run inside the `state.img` read now runs later in the boot. The profiler then charged it to whichever phase it interrupted, so `cache-load-unit` read 27 ms where loading the units takes about 4 ms (#264). `CHAMPACA_PROF` now reports collections on a line of their own. `cache-read-library`'s 3.4 ms against 0.2 ms was a difference between the two caches' library files: with files of the same size it takes 3.5 to 4.3 ms on either layout.

A save merges the run's new entries into the extras under a lock (an OS file lock on `extras.lock`, waited for up to 5 s, which the system drops if the process holding it dies), writes a new data file and index beside the old ones, and renames them in. Programs that run at the same time add to one cache without losing each other's entries. A save that can't get the lock keeps no new class entries and says so on stderr, and the classes compile again in a later run. The lock needs jolt 0.8.29 or later. On an older jolt saves go ahead without one, so two programs saving at the same moment can lose one's new entries. The exit save of a program that added classes took about the same time as before on a fresh cache (770 ms against 740 ms) and 100 ms less on the full-test one (586 ms against 692 ms), since it no longer rewrites 7.6 MB.

An entry is three pieces, the class map, its vtable and its methods (spikes 73 and 74), and a thaw parses only the first. The other two are three quarters of an entry's text. A vtable is read when a subclass links or a registration is rebuilt, the methods when a call to the class is compiled, a subclass links or the class is reflected on. A class restored from the cache needs none of these on a warm run.

Class registrations are most of a generation's code: 9.4 MB of the 14.7 MB that `jolt test` wrote, with method bodies the rest. Loading only the bodies lazily would have saved 40 ms.

### Classes from jars and directories

A class from a jar goes in its jar's file under `lib/` in the key directory, one file per jar (by its canonical path), and a class from a directory goes in that directory's file the same way. Its compiled code goes in the same generations as JDK code.

The JDK can't change under a cache, since the key covers it, but a jar or a directory can, so each entry records what it was built from. A class's own fingerprint is the CRC-32 and size of its class file. For a jar's class those come from the zip's directory without inflating anything. A directory's class file is read for it, and the class is parsed from those same bytes. When a class loads from other bytes (a load retried after a failure, say), its fingerprint is taken from those, so an entry can't pair one version's fingerprint with another's code.

A directory's class keeps the bytes it was loaded or restored from for the rest of the run, about what its class file weighs. A method the restored entry didn't have then compiles from the version the class was restored as, and stack frames read their line numbers from the version that's running, even when the file has changed or gone since. The JVM likewise keeps running the class it loaded. Reading a loaded class's bytes this way never changes what the cache records. A jar's class is read from the jar again and checked against its fingerprint, and if the bytes differ the run stops with an error naming the class. `test/libcache/edit` checks the directory case in three runs: the second replaces a restored class's file, then reads one of its stack frames and calls a method the cache lacks.

A class file written into an earlier classpath directory while the program runs may go unseen. A class the cache restores comes from where the run first found it, where the JVM would load the new file. A class that compiles from its file records the fingerprint of the bytes it was parsed from.

The entry also records the fingerprint of every other classpath class that its link or its compiled methods read, along with everything those classes inherit from. The superclasses decide a field's slot, so a class whose own bytes didn't change still moves its fields when a superclass gains one.

When a run needs a class, it finds it on the classpath as usual and uses the cached entry only when its fingerprint and every one it recorded still match. Otherwise the class compiles as if there were no cache, and the next save replaces the entry.

A classpath class that depends on one a class loader defined isn't kept, and neither is a method whose code reads one, since on the JVM the application loader couldn't see it. Nor is a method holding an instruction that throws because a class isn't there, a class file doesn't parse or a method is missing, so the run after the file is added or fixed sees it (`test/libcache/fix` checks a class file cut short, then whole).

A class a loader of the program's own defines is kept the same way. That means `ClassLoader.defineClass` from a loader that isn't one of the JDK's: Spring Boot's fat-jar launcher, Quarkus's fast-jar RunnerClassLoader, a plugin's `URLClassLoader` ([running Java programs](running-java-programs.md#frameworks)). The entry goes by the fingerprint of the bytes the loader handed over, in one file per class path, since the bytes have no path of their own. The next time a loader defines a class of that name from the same bytes, the entry is restored instead of parsed.

Because the loader decides what the names mean, such a class's dependencies are checked in two steps, each asked of the defining loader. The classes it inherits from are checked when it's defined. The classes its cached methods read are checked when the first of them is called, which is when translating it would have loaded them. A dependency whose bytes changed makes the cached methods compile again (`test/libcache/def`). A hidden class, one defined without a name, or one a JDK loader defines isn't kept. The loader is asked for every class the cached methods read at that first call, where the JVM would ask for each when the code that names it first runs, so a loader that logs or counts its loads sees them earlier and together.

A lambda's class can't be made again from its name alone, so an entry whose code names one is used only while that class is in the class table. That class takes its interfaces' default methods into its vtable and goes in `state.img` like a JDK class, so its name carries the fingerprints of the classpath and loader-defined interfaces it implements. Otherwise a jar's interface that gained a default method between runs would leave the next run with the earlier class, and calling the new method would throw `AbstractMethodError`. `test/libcache/lam` checks it in eight more runs: the interface from jars, then from directories, then from one directory holding v1's interface and then v2's.

Before classpath classes were cached, Jackson's probe in `test/libs` compiled about 2,170 of their methods on every run. A warm run took 5.22 s and takes 1.34 s (medians of five interleaved runs; the JVM takes 0.28 s). Of what's left, boot is about 0.23 s and loading some 4,700 cached units about 0.25 s, and the class entries cost something to parse: all 584 of Jackson's take about 150 ms.

A class from a classpath directory is cached with Chez's inspector information, because a stack trace reads its line numbers from it ([how it works](how-it-works.md#stack-traces)). JDK code goes without, and so does a jar's class by default, since the information costs about as much memory as the code itself ([memory](#memory)). With `CHAMPACA_LINES=all`, which gives jar classes lines too, it costs Jackson 3.3 MB of generations (20.1 MB against 16.8) and about 0.1 s a warm run (1.34 s against 1.24). The 19 methods the probe still compiled were its own, from the directory `target/libs/Jack`, which is cached too.

Jackson's classes unpacked into a directory (1,103 class files) took 5.49 s a warm run before directories were cached and take 1.47 s (medians of five interleaved runs); reading every class file for its CRC is part of that. Rebuild one class there and run again, and only that class compiles, appending a generation of about 22 KB that stays, like any replaced code, until the key directory goes. `javac` writes the same bytes for an unchanged source (the 223 class files of `test/java`, compiled twice, came out identical), so a full rebuild recompiles only the classes that changed and those that depend on them. A warm `Hello` is unchanged (0.42 s against 0.41).

Cached code takes more memory than code compiled in the process. That run peaks at 568 MB against 508 MB when it compiled everything, and the same classes from jars peak at 557 MB; the 11 MB between them includes the class files the run holds on to.

A jar's or a directory's file is read the first time a run loads a class from it, so a run pays only for the jars it uses, and a program without any never reads one. A warm `Hello` on a cache holding Jackson's 1 MB of entries reads none of them.

Every program shares the cache, but the files go by the jar's or directory's path, so two programs on different versions of a library, at different paths in `~/.m2`, keep their own entries. The classes a program's own loaders define go by the program's class path, which keeps two fat jars at different paths apart too. A class restored that way is still checked against a sealed superclass or interface, since the same bytes can come from another loader whose unnamed module the sealed type doesn't share (`test/libcache/def`, runs 13 to 15). A jar rebuilt at one path (a snapshot, an uberjar) replaces its own. A file no run has read for a week is deleted the next time a run writes one, though a replaced entry's compiled code stays in its generation file until the key directory goes. `CHAMPACA_STATS=1` says how many classes came from the library cache and how many methods of classpath classes compiled.

`jolt test` checks it with `test/libcache`, one program run fourteen times over jars and directories that change between runs. The output includes a jar class's code source, its package and one of its stack frames. `Base` gains a field in `base-v2.jar`, `Sub`'s bytes are the same in both jars, and `lc2.User`, in a jar of its own, writes `Sub`'s field without naming `Base`. The fifth and sixth runs put `Base` in a directory ahead of the jar, and the sixth gets it back from the cache, with `LibCacheMain` from its own directory. Each run also checks a minimum count of classes from the cache.

The seventh run, back on `base-v1.jar`, gets `Base` from that jar's own file, which the `base-v2.jar` runs left alone. The next three rebuild one path: `base.jar` holds v1, then v2 is copied over it, and its file's v1 entries must not answer for it. The last four do the same with a directory, `base-dir`, as `javac -d` rebuilding into one would. One of them copies in a `Base` of the same size as v1's with another string in it, so only the CRC tells the two apart.

`test/libcache/def` does the same for classes a loader of the program's own defines. A loader reading class files from a directory off the class path defines `A`, `B` and the interface `F` that a lambda in `A` implements. A `B` with a field added before the one `A` reads makes `A`'s cached methods compile again, while `A` itself comes back from the cache.

### When it's rebuilt

The directory name is a hash of everything the compiled code depends on. That's the JDK (its `release` file plus the size and mtime of `lib/modules`), the translator's own source, the jolt build (`jolt.host/build-id`, which names the exact build, so a release and a source build of one tag get separate caches; a jolt older than 0.8.29 gives its `*jolt-version*` instead) and the Chez Scheme version under it, and whether `CHAMPACA_BT` is on. In an [app bundle](app-bundles.md), where a copy changes every mtime, a CRC-32 of the image's index stands in for the size and mtime; the index names every resource with its offset and sizes. Change any of them and the next run builds a fresh cache in a new directory.

The runtime and the compiled methods call jolt's own procedures, so from jolt 0.8.29 on, two jolt builds never share a cache, even on one Chez. The price is a cold start after every jolt upgrade, and after every new local build. An older jolt is keyed by its version string alone, so two builds that report the same version share one cache and a rebuild doesn't start cold. Run `jolt warm` once after switching to get the common JDK paths back.

Two switches control it:

```sh
CHAMPACA_CACHE=off jolt -M -m champaca.main classes Main          # don't read or write it
CHAMPACA_CACHE_DIR=/tmp/ldk jolt -M -m champaca.main classes Main  # keep it somewhere else
```

### Upkeep

Old key directories are cleaned up when a new cache is written: any sibling directory no run has loaded for 7 days goes, along with leftovers from an interrupted write. A cache hit marks its directory as used, so another key still in use, such as the `CHAMPACA_BT` one, stays as long as something runs with it every week. Besides the age rule, only the 16 most recently used key directories are kept. That matters while the translator itself is being edited, because every edit makes a new key and a day of that would otherwise leave gigabytes behind.

Inside a key directory, a save that writes a generation also deletes the generations no run has loaded from for a week. A process marks a generation as used the first time it loads a unit from it. A class whose code was in a deleted generation compiles again on its next use, and that run's save caches it in a new one. The same save deletes week-old temp files a crashed save left, and `extras-*.dat` files the current `extras.idx` doesn't name. Age is what bounds the directory, since almost nothing in it goes unreferenced: of the 335 generations (99.8 MB) a full `jolt test` left on 2026-11-25, 328 (99.7 MB) were still named by some class entry, so compacting them into fewer files would have freed almost nothing. A process that is reading a generation when another deletes it keeps reading its open file. One that opens it afterwards finds it missing and compiles.

Deleting a key directory under `~/.cache/champaca` is always safe; the next run rebuilds what it needs. Leave `jolt/` beside them unless you mean it, since it holds the pinned jolt build. A `jmods/` there is left from versions that copied the JDK's jmods and can go.

### Memory

Most of a warm process is champaca's own data. Take the Spring Boot benchmark's extracted jar, warm (`bench/`), before the work of 2026-10-29. Chez's `(object-counts)` after a full collection showed a 592 MB live heap in a 1.2 GB peak RSS: strings 318 MB, pairs 103, compiled code 64, vectors 38. The Java objects themselves were under 15 MB (85k objects, 22k byte arrays).

The strings were the class entries from `state.img` and the library files, kept as Chez strings at four bytes a character (122 MB for 3.3 MB of files), then the thawed class maps' strings, with every method key and descriptor read apart per class (87 MB), the 159k interned symbols' names (46 MB) and compiled code's literals. The pairs were the inspector information of the classpath classes' code: 4.3 million of them, with 73k return-point records and their live-variable masks, about 100 MB in all.

Three changes took the same run to a 352 MB live heap, 816 MB committed and 881 MB peak RSS. Class entries are kept as UTF-8 bytes until thawed. Thawing interns their strings, and so does registering a class's reflection metadata. And Chez's inspector information is compiled in only for classes from classpath directories, where the developer's own build lives, and for the classes defined while a source file runs. A jar's class or another loader-defined one names its file in a stack trace but no line, as JDK frames do, and an inlined leaf of it that throws from a check shows its caller's frame ([limitations](limitations.md#other-gaps)). `CHAMPACA_LINES=all` gives them lines and is its own cache key, since the cached code differs; `off` keeps lines out for directory classes too. The generation files shrank from 107 to 51 MB with it, and a warm `Hello` peaks at 240 MB instead of 340.

What's left is the compiled code (64 MB and its relocation tables), the symbols naming every method and vtable slot (46 MB of names), the thawed class maps and the collector's copying space. Committed memory runs about twice the live heap, and `heap-reserve-ratio` makes no difference to it. The two intern tables (thawed entries' strings, registered classes' metadata strings) only grow, so a program that defines many classes with distinct names or descriptors keeps one copy of each for the process.

`jolt heap <classpath> <Main> [types|roots|java]` (`tools/heap.clj`) takes these measurements for any program. It reports the live heap by object type after a full collection, what each of the runtime's tables and `champaca.state`'s state atom holds (with symbols and code as leaves, since a symbol's value reaches everything), and the Java object graph from the static fields.

A class's parsed class file is kept after it's loaded, because compiling more of its methods needs the bytecode and the constant pool. Most classes compile a few methods early and nothing after, though, and kept for every class the parsed files were nearly a quarter of Jackson's probe's live heap: 66 of 292 MB, the constant pools 48 MB of it (measured with `tools/heap.clj` on 2026-11-12). So the process keeps the 256 most recently used and parses any other again from its bytes when one of its methods compiles, as it already did for a class restored from the cache. The probe's heap after `main` went from 292 to 263 MB at the same speed, with every method compiled on each run, and a cold `Hello` spends about 8 ms re-parsing. Hidden classes, which are renamed after parsing, and generated ones, which have no bytes, keep theirs. `CHAMPACA_PARSED_LIMIT` sets the number.

Spike 76 looked at what's left with Chez's object backreferences, which name what holds each object. By then, after the lazy class entries (spikes 73, 74), the extracted jar's live heap on a warm start was 312 MB. A fifth of it was strings, and most of those were names.

Chez gives every top-level variable in a mutable environment, jolt's included, a label gensym on its first definition or reference, and the variable's value lives in that gensym. Its unique name is a fresh string of `*top*:` and the whole name. With one global per method, static field and conflict stub, that came to 65,000 gensyms and 20 MB of names nothing else shared.

A symbol whose `*top*` property is the symbol itself is its own label, as every symbol of Chez's scheme environment is. champaca labels its globals that way before anything refers to them: `define-global!` for the definitions, and a walk over every generated form before it's expanded, so a cached unit and the process loading it agree on the label. A symbol that already has a label keeps it, and one already bound, a Scheme or jolt procedure, is left alone. The warm start's live heap went from 312 to 285 MB, peak RSS from 762 to 714 MB, and the start from 2.58 to 2.47 s (four alternating runs each).

What remains is mostly the generated code itself: compiled code with its relocation tables, about 75 MB, plus 10 MB of bignums that are the collector's live-slot masks for return points in frames wider than a fixnum. The plain symbols' names take 18 MB. The library cache's packed entries take 20 MB and are kept for the run, because a dependency that turns out changed has to drop its entry from the jar's file.

## The call-site cache

Picking an overload ([calling-java](calling-java.md#which-overload-runs)) walks the class and its supertypes for methods with the right name, then scores each one against the arguments. That's slow to repeat in a loop, so `invoke`, `invoke-static` and `construct` remember the choice.

The key is the class, the method name and the *kind* of each argument: a Java value's class, an integer's range (byte, short, int, long or bigger, since a `byte` or `short` parameter takes only an integer in its range), or the jolt type for anything else. A vector counts by the kind its elements share, whatever its length. For a vector of integers that's the widest range among them, which decides which array it fits. The scoring looks at exactly these things, so the cached answer is the one a fresh lookup would give. Any other vector whose elements are of mixed kinds isn't cached, and a failed lookup is never stored, so it fails the same way every time.

Microseconds per call after warm-up, cache off and on:

| Call | Off | On |
|---|---|---|
| `invoke` `StringBuilder.length` | 6.33 | 1.02 |
| `invoke` `ArrayList.add` | 9.77 | 1.55 |
| `invoke` `ArrayList.size` | 6.86 | 0.85 |
| `invoke-static` `Math.max` | 4.41 | 1.25 |
| `invoke-static` `String.valueOf` | 10.04 | 2.55 |
| `invoke-static` `Arrays.asList` with a vector | 7.46 | 3.14 |
| `construct` `StringBuilder(String)` | 5.71 | 3.05 |
| `call` `length` with its descriptor | 0.85 | 0.85 |

So a cached `invoke` comes close to the descriptor-based `call`.

Much of what every call cost was the API reaching the runtime. Each entry point called Scheme through `jolt.scheme/call`, which looks the procedure's name up on every call (it has to, since a program may redefine one), and a call made three or four of those: taking the runtime's lock, the call itself, giving the lock back. The API now resolves the procedures it calls on every crossing once, through `jolt.scheme/proc`, and keeps them. A `define-class!` a test replaces is still looked up each time. Measured from a compiled namespace, 2026-11-15:

Each call also wrapped its work in two closures, one for the lock and one for turning an exception into an `ex-info`, and converted its arguments through `apply` over a lazy `map`, which cost about as much as the call into Java. Those run in line now (`java-call`), and `invoke`, `invoke-static` and `construct` take up to three arguments without `apply`.

| Call | Before | Procedures kept | In line too | Statics kept |
|---|---|---|---|---|
| `invoke` `Point.getX` | 2,791 ns | 1,272 ns | 552 ns | 552 ns |
| `get-field` | 2,229 ns | 663 ns | 521 ns | 521 ns |
| `get-static` `Integer.MAX_VALUE` | 2,664 ns | 1,271 ns | 1,121 ns | 395 ns |
| `invoke-static` `Integer.valueOf` | 3,582 ns | 1,902 ns | 1,033 ns | 780 ns |

`get-static` and `set-static!` used to find the field by name on every call, turning the class name's dots into slashes and building the field's global name each time. They keep what they found now, per class-name string and field name, so a jolt literal finds it again with one `eq?` lookup; `invoke-static`'s cached call site keeps its class's record, and an initialized class costs one field read. A scalar argument (a number, a string, nil) also skips `->arg`'s collection tests. Of `get-static`'s 395 ns, about 30 are now on the Scheme side; taking the runtime's lock and giving it back costs about 165 ns from jolt.

`get-field` and `set-field!` keep what they found the same way, per class and field name: the field and its slot. The Scheme side of a `get-field` went from 161 to 14 ns, so most of what's left of it is the lock and the trip from jolt, about 150 ns less than the table's 521.

Measuring this from `jolt -e` overstates every number, because a top-level form's var lookups cost more there than in a namespace's compiled code.

`CHAMPACA_CALL_CACHE=off` turns it off, which is handy for checking whether a surprising result comes from the cache. `examples/callsite.clj` exercises it: one call site gets arguments that need a different overload each time.

The table holds at most 4096 entries and empties itself when full, so a call site that sees endless new argument kinds can't make it grow without bound.

## Files

Every byte a file, socket or zlib stream moves gets copied between native memory and the Java `byte[]`. That copy checks the slice's bounds once and then moves four bytes per loop turn. When a `byte[]` was a Scheme vector with one word per element, that was about 1.2 ns per byte; it's a bytevector now ([byte arrays](#byte-arrays)). A file read or write moves up to 64 KB per system call, as a `read` into a 64 KB buffer asks for. Measured on 2026-11-15 over a 100 MB file in the page cache, warm:

| | HotSpot | champaca |
|---|---|---|
| `FileInputStream.read` into 64 KB | 8,985 MB/s | 735 to 752 MB/s |
| `Files.readAllBytes` | 4,584 MB/s | 223 to 250 MB/s |
| `BufferedReader.readLine` | 945 MB/s | 73 to 85 MB/s (46 before the decode copies below) |
| `FileOutputStream.write` from 64 KB | 509 MB/s | 673 to 688 MB/s |

Before that change, the copy cost 2.8 ns a byte and a read stopped at 4 KB, which made reads and writes 2 to 3 times slower (236 and 311 MB/s). What's left is the element-per-word layout itself, plus, for text, decoding characters in Java code, which no copy can speed up. Writes landing above HotSpot's figure shouldn't be read as champaca being faster: a single run against the page cache varies that much.

Reading lines spent 60% of its time in three small JDK loops that HotSpot replaces with intrinsics: `StringUTF16.compress`, which makes every `String` from a `char[]`, and `StringLatin1.inflate` and `StringCoding.countPositives`, which run every ASCII decode. `strings.ss` overrides them with Scheme loops that check the ranges once and then read and write without checks. When a range is out of bounds or an array is null, they run the Java loop's steps in its order instead, so the same elements are copied before the same exception, with HotSpot's message. On a 100 MB file, `readLine` went from 52 to between 73 and 85 MB/s (HotSpot 836 on that run). What's left is `readLine`'s own scan for the line end and the copy itself. `StringDecodeCheck` covers the three methods directly, through reflection with `--add-opens`, edge cases included.

## The pinned jolt

Inside this repo, `deps.edn` names a jolt commit, the v0.8.34 tag (the tasks need 0.8.26 or later, for `System/mapLibraryName`):

```clojure
:champaca/jolt {:git/url "https://github.com/jolt-lang/jolt.git"
                :git/sha "c9560a078514de45a6fc09c5b6c8a49cfc5dfc17"}
```

It's built from source, not taken from a release binary. Built that way, v0.8.24 ran a warm `Hello` in 0.42 s (median of eight, interleaved, on a loaded machine), where the installed release binary of the same version took 0.59 s and started jolt itself 70 ms slower. The same held for 0.8.23 (0.32 s against 0.45 s). A local build of v0.8.23 runs a warm `Hello` as fast as one of v0.8.24, so the gap came from how the release binaries were built and not from jolt's code.

From 0.8.21 on, the macOS release workflow configured Chez with `CFLAGS=`, which drops Chez's own `-O2`, so the C runtime in those binaries (the collector, the fasl reader) was unoptimized. A jolt linked over each kind of Chez starts in 0.215 s against 0.164 s, and collects 2 to 3 times more slowly ([jolt#1597](https://github.com/jolt-lang/jolt/issues/1597), fixed by [jolt#1598](https://github.com/jolt-lang/jolt/pull/1598)). The fix shipped in 0.8.27, whose macOS arm64 release binary is as fast as a source build again: a warm `Hello` in 0.441 s against 0.436 s, and jolt itself starting in 0.130 s against 0.124 s (medians of eight, interleaved, on a loaded machine, 2026-11-13).

0.8.24 is the minimum because it's the first release where `String(byte[], offset, length, charset)` copies only the slice ([jolt#1413](https://github.com/jolt-lang/jolt/pull/1413)). Champaca reads the runtime image's string table that way, and on an older jolt each read cost the whole table. It also has `java.io.RandomAccessFile` ([jolt#1375](https://github.com/jolt-lang/jolt/pull/1375), since 0.8.23) and a shutdown watcher that doesn't end the process when a profiling signal arrives ([jolt#1462](https://github.com/jolt-lang/jolt/pull/1462)).

jolt's Chez Scheme patches 0006 and 0007 fix foreign calls with arguments on the stack ([jolt#1502](https://github.com/jolt-lang/jolt/pull/1502)), and jolt's release binaries carry them. Since jolt 0.8.28 so does `make build`, the pinned build included, because it provisions its own Chez with jolt's patches and never uses one found on `PATH`. An older source build used a system Chez such as Homebrew's as it was. So before making a call an unpatched Chez gets wrong, champaca asks `jolt.ffi/stack-args-correct?` (0.8.27, [jolt#1632](https://github.com/jolt-lang/jolt/pull/1632)). A release binary of 0.8.27 answers true, and the seven such signatures in `test/java/ForeignCheck.java` are called and return HotSpot's values. A source build older than 0.8.28 answers false and champaca refuses them (see the foreign function notes in [limitations](limitations.md)).

`jolt jolt` builds the pinned commit:

```sh
jolt jolt        # about 45 s, once per pin
jolt test        # prints which jolt it picked
```

It makes a detached worktree of a jolt checkout (`$JOLT_SRC`, else `~/dev/jolt`, cloned from the URL if neither exists) at `~/.cache/champaca/jolt/<sha8>/src` (`<sha8>` being the commit's first eight characters), runs `make build` there and copies the binary next to it. `jolt test` uses `$JOLT` when it's set, then the pinned build, then whatever `jolt` is on your `PATH`.

The pin only affects this repo's tasks that run jolt (`test`, `libs`, `example`, `nrepl`, `bench`). Champaca itself works on any released 0.8.24 or later. A new pin starts the startup cache cold, since the cache is per jolt version, so run `jolt warm` after switching.

## The generated code

`test/java/Bench.java` computes `fib(32)` and a 50-million-step loop with `long` arithmetic. With a warm cache it takes 0.50 s on champaca, about 0.33 s of that startup, against 0.15 s on the JVM, which needs about 0.11 s just to start. It took 1.79 s before the work below, so its computing went from about 1.46 s to 0.17 s.

Four changes did it, each measured on its own first:

- **Int and long wrapping inline.** Every `int` result was wrapped by calling a procedure, and every `long` result by a procedure whose mask was a bignum, so each `long` add became bignum arithmetic. Macros handle the fixnum case inline (a Chez fixnum always fits a `long`) and leave bignums to the procedures. That alone took `Bench` from 1.79 s to 0.78 s.
- **No assignment** in methods without exception handlers ([how-it-works](how-it-works.md#the-shape-of-a-translated-method)). A hand-written version of the loop ran in 368 ms with `set!`, 692 ms with `set!` on block parameters, and 134 ms with only `let`s.
- **Symbol-keyed dispatch with inline caches** for virtual and interface calls, and symbol-keyed classes for `new` and initialization checks.
- **Inline field and array access**, and `synchronized` methods released through `dynamic-wind`, which costs about 7 ns to set up against 33 ns for a `guard`.

What single operations cost, measured in a loop of two million, before these changes and now, with the later work below included:

| Operation | Before | Now | JVM |
|---|---|---|---|
| Empty loop step | 20 ns | 2.2 ns | 1.2 ns |
| Static call | 12.7 ns | 2.5 ns | 0.4 ns |
| Virtual call | 54 ns | 3.8 ns | 0.5 ns |
| Interface call | 83 ns | 6.7 ns | 0.8 ns |
| Field read and write | 24 ns | 4.0 ns | 1.1 ns |
| Static field read and write | 8.3 ns | 3.2 ns | 1.0 ns |
| Array read and write | 28 ns | 3.9 ns | 1.1 ns |
| `new` | 96 ns | 12 ns | 4.4 ns |
| Calling a method with try/catch | 45 ns | 21 ns | 0.6 ns |
| Calling a `synchronized` method | 111 ns | 22 ns | 9.3 ns |
| `AtomicInteger.incrementAndGet` | 636 ns | 13 ns | 7.2 ns |
| `ReentrantLock` lock and unlock | 1435 ns | 34 ns | 13 ns |
| `StringBuilder.append(char)` | 390 ns | 36 ns | 2.0 ns |

### Int arithmetic

An `int` is a fixnum in `int`'s range by construction, yet generated code did its arithmetic with Chez's checked `fx+`, `fx<` and the rest. Those test every operand for a fixnum each time, which was about a third of an `int[]` sum's time. Codegen emits macros from `runtime.ss` instead (`ix+`, `ix<`, `ix-and`, `int-div` and the rest, from spike 86) that expand to the unchecked forms (`#3%fx+`). `imul` is `fx*/wraparound` rather than generic `*`, since only the low 32 bits are kept, and `idiv` and `irem` test for zero inline instead of calling a procedure.

Under `CHAMPACA_BT` the macros keep their checks. Every native champaca provides with an `int`, `boolean`, `byte`, `char` or `short` result is also checked to return a fixnum in range, so a run with it set catches a value that isn't an `int` where the unchecked operations would compute garbage. A million elements, with a warm cache:

| Kernel | Before spike 86 | Now | JVM |
|---|---|---|---|
| summing an `int[]` | 3.5 ms | 2.2 ms | 0.32 ms |
| filling an `int[]` with `i * 3` | 3.8 ms | 2.2 ms | 0.16 ms |
| a for-each loop xoring an `int[]` | 2.9 ms | 2.2 ms | 0.32 ms |
| a `31 * h + b` hash over a `byte[]` | 4.4 ms | 3.5 ms | 0.96 ms |

Values from jolt are held to the same rule where they enter: an `int` parameter or an `implement` result refuses `1.5` or `nil` ([calling-java](calling-java.md#with-descriptors)).

### Long arithmetic

A `long` is an exact integer. Up to 60 bits that's a Chez fixnum and costs what an `int` does. Past 60 bits it's a bignum, and hashing, random numbers and `BigInteger` live there. Generic `*` on two such longs made a bignum of up to 128 bits, and cutting it back to 64 took three more bignum operations, so `x = x * 3 + 1` ran about 110 times slower than on the JVM. Generated code uses macros from `runtime.ss` instead (`ladd`, `lmul`, `lshl` and the rest, from spike 84). Two fixnums stay inline. Anything else goes to a procedure that does the 64-bit operation on 32-bit halves in fixnum arithmetic and makes one bignum, the result. An `lcmp` followed by a branch on its result is one comparison, which never allocates.

That still left a bignum for each result past 60 bits. So a long that long operations make and use stays two fixnum variables inside a method, its high and low 32 bits (spike 85). It becomes one value only where something else takes it: a call, a field or array store, a return, or a jump with it on the stack. An operation works on halves when an operand already is in halves or when its result goes straight on to another long operation. Otherwise it's the boxed macro, so a sum of small longs costs what it did. A long local that's only ever loaded and stored as a long, and gets a long operation's result somewhere, stays as halves from block to block too, unless an exception handler reads it. Kernels of a million steps, with a warm cache:

| Kernel | Before spike 84 | Spike 84 | Now | JVM |
|---|---|---|---|---|
| `x = x * 3 + 1` | 83 ms | 23 ms | 2.5 ms | 0.7 ms |
| FNV-1a over 1 MB | 60 ms | 27 ms | 4.0 ms | 1.3 ms |
| xorshift64 | 160 ms | 60 ms | 4.4 ms | 1.9 ms |
| MurmurHash3's `fmix64` | 333 ms | 102 ms | 7.4 ms | 0.8 ms |
| `Random.nextLong` | 407 ms | 108 ms | 45 ms | 16 ms |
| a long multiply, divide and remainder | 72 ms | 21 ms | 23 ms | 1.0 ms |
| comparing longs near the range's ends | 92 ms | 19 ms | 3.6 ms | 0.3 ms |
| a sum that stays under 60 bits | 2.2 ms | 2.0 ms | 2.1 ms | 0.3 ms |
| 100,000 `BigInteger` multiply and `mod` | 980 ms | 360 ms | 245 ms | 20 ms |

The multiply, divide and remainder row got a little slower: the product is made in halves and then boxed for `ldiv`, which works on whole values. `Random` and `BigInteger` keep their longs in fields and arrays, so they box at every store. `test/java/LongOpsCheck.java` checks every operation against the JVM's results on values each side of the fixnum edge, the halves' edges and the range's ends. `test/java/LongFuzzCheck.java`, generated by `test/fuzz/LongFuzzGen.java`, runs 60 random methods on longs (arithmetic, shifts, comparisons, conditional expressions, `x++`, arrays, fields, calls, a `try` whose handler reads the locals) and has to print what HotSpot prints.

### Exception handlers

Methods with an exception table came later, and at first they ran every block through a trampoline, with a `guard` around each block and every local assigned with `set!`. A loop inside a `try` paid for a `guard` on each step. Only entering a `try` region costs anything ([how-it-works](how-it-works.md#the-shape-of-a-translated-method)). The handler goes onto Chez's handler stack directly instead of through `guard`, which takes a full continuation and reads the continuation marks: about 17 ns against 36 ns, measured on their own. Measured the same way, before and after, with calling a method that has a try/catch in the table above:

| Operation | Before | After | JVM |
|---|---|---|---|
| A loop step inside a `try` | 79 ns | 2.4 ns | 0.9 ns |
| The same, with a handler that reads the loop's locals | 73 ns | 3.8 ns | 1.0 ns |
| A `try`/`catch` inside a loop | 44 ns | 25 ns | 0.9 ns |
| A `try`/`finally` inside a loop | 44 ns | 27 ns | 0.9 ns |
| A `synchronized` block | 88 ns | 56 ns | 10.5 ns |
| Throwing and catching an exception | 600 ns | 600 ns | 380 ns |

### Records, monitors and type tests

Three things were left that every program pays for, found by timing each piece of a `synchronized` block and of `HashMap.get` on its own:

- **Record accessors were procedure calls.** Chez inlines a record's accessors and type check into code compiled later only when the record type is nongenerative, so its descriptor is known at compile time. Objects, arrays, classes and monitors are sealed and nongenerative records, which made every field read, array access and dispatch cheaper. A field set and read on a plain record took 4.6 ns against 2.2 ns on a sealed nongenerative one, the same as on a vector.
- **A monitor lived in a weak table** and its owner came from a thread parameter. An object keeps its monitor in its own record, and the owner is compared with the GIL's owner ([how-it-works](how-it-works.md#threads)). A static `synchronized` method also looked its class mirror up by name on every call, and finds it once instead.
- **`instanceof` and `checkcast` compared class names** and walked the class hierarchy on every test, so `String.equals`, which tests `instanceof String`, took 188 ns (the table below). Each site keeps the last class it saw with its answer, and each initialization check and `new` keeps its class once it's initialized. A site that sees many classes misses that one-class cell most of the time, so each class also remembers its answers, keyed by the site's own type name. A loop of `instanceof` tests over eight classes took 5.3 s for 12 million tests without that and takes 0.19 s (HotSpot 16 ms), and Clojure loading five libraries from source went from 25 s to 10 s warm. Peak memory on that Clojure run rose from 945 to 1037 MB. A variant with much smaller tables peaked at the same figure, so the tables aren't what grew, and the cause wasn't found.

| Operation | Before | Now | JVM |
|---|---|---|---|
| `String.equals`, unequal | 188 ns | 38 ns | 4.6 ns |
| `HashMap.get`, `Object` keys | 191 ns | 35 ns | 6.0 ns |
| A `synchronized` block | 60 ns | 37 ns | 10.3 ns |
| `StringBuffer.append(char)` | 112 ns | 62 ns | 12.6 ns |
| Throwing and catching an exception | 600 ns | 340 ns | 380 ns |

Stack traces made a throw dearer again. `fillInStackTrace` walks the continuation and keeps a pair per frame, about what HotSpot pays for its backtrace. Measured with 100,000 of each, constructing a `Throwable` 20 frames deep went from 220 ns to 1.2 us (JVM 550 ns), and throwing and catching across 20 frames from 500 ns to 1.35 us (JVM 1.3 us). The frames stay in the throwable's own field. Holding them in a weak table under the throwable kept each dead throwable's frames alive until a collection swept its entry, which cost another 1.5 us a throw. Code that never throws pays nothing: the pc markers are constants the optimizer drops, and a `try` entry costs what it did.

JDK code stays without Chez's inspector information, which the line numbers come from. With it the cache was 6.5 MB against 4.2, and a warm start 0.02 to 0.04 s slower (Hello 0.30 to 0.32 s, JdkLib 0.34 to 0.38 s, medians of 5 alternating rounds).

### Arrays and small calls

A loop comparing two 100-byte arrays took 7.0 ns per element. A plain Chez loop over two vectors, measured on its own, takes 2.4 ns per element in safe mode and 0.6 ns unchecked, so most of the 7 ns was checks, and several ran twice. `array-ref` checked the index against the vector and then `vector-ref` checked it again, and `array-length` made a procedure call for its null check. The array macros check null and bounds once, then use Chez's unchecked vector access (`#3%vector-ref`), which is safe because the index has just been checked against that vector. That brought the loop to 4.4 ns per element, against 0.6 ns on the JVM.

Even checked once, an access still tested for null, read the array's vector out of its record and compared the index with its length, and the loop's test read the length again, every step. So a loop is versioned, as upstream OpenLDK does it (spike 87). In a method without exception handlers, an innermost loop that does something to an array held in a local the loop never assigns is entered through a check, made once, that each such local holds an array. If they all do, a copy of the loop runs with each array's vector and length taken before the first step, so an access compares its index with that length and nothing else, and `a.length` is a variable. A null or anything else runs the loop as it was, so an exception comes where it would have.

Bounds checks stay. Dropping them saved 0.1 of 1.7 ms in a hand-written copy and would need a proof about the index. A million elements, with a warm cache, after spike 86's [int arithmetic](#int-arithmetic):

| Kernel | Before | Versioned | JVM |
|---|---|---|---|
| summing an `int[]` | 2.27 ms | 1.72 ms | 0.32 ms |
| summing a `long[]` | 2.69 ms | 2.01 ms | 0.32 ms |
| a `double[]` dot product | 5.31 ms | 3.64 ms | 0.95 ms |
| a for-each loop over an `int[]` | 2.22 ms | 1.44 ms | 0.32 ms |
| filling an `int[]` | 2.22 ms | 1.70 ms | 0.16 ms |
| summing to a bound `n` passed in | 2.06 ms | 1.72 ms | 0.32 ms |

The copy doubles the loop's code. A loop that reads a local the copy doesn't use as an array (`this` in `this.data[i]`, say) still gets one, which is then dropped, and its entry is one more tail call. Recursion inside such a method reaches about 25% less deep before `StackOverflowError`, still far past the JVM's default.

`test/java/ArrayLoopCheck.java` checks against HotSpot the cases where the copy and the original could differ: nulls with and without steps, an index past the end after side effects, a second array that is null only when read, arrays the loop reassigns, jagged grids, `break` and `continue`, stores of every width, stack traces from inside the copy, and arrays moved by `dup_x1` and `swap`, which only hand-made bytecode does. Upstream's `ArrayLoopProbe`, `InlineLeafProbe` and `PrimitiveOptimizationProbe` run as they are.

Calls themselves cost little here: a call to a static method is about 1 ns on top of the loop, 3 ns into another class with its initialization check. Code like `StringBuilder.append` makes many of them, though, so small leaf methods are inlined and calls that can only reach one method skip dispatch ([how-it-works](how-it-works.md#the-shape-of-a-translated-method)). A static call to a leaf costs nothing beyond the loop around it.

| Operation | Before | Now | JVM |
|---|---|---|---|
| Comparing two 100-byte arrays | 708 ns | 446 ns | 57 ns |
| `String.equals`, unequal, 3 characters | 38 ns | 27 ns | 4.8 ns |
| `String.length` | 10 ns | 6.7 ns | 1.9 ns |
| `ReentrantLock` lock and unlock | 42 ns | 34 ns | 13 ns |
| `StringBuilder.append(char)` | 42 ns | 36 ns | 2.0 ns |

Reading a 4 MB file a byte at a time through a `BufferedInputStream`, which takes a lock and a `try` for every byte, went from 2.1 s before any of this to 0.79 s, then 0.44 s, then 0.28 s, against 37 ms on the JVM.

What's left is spread thin: each method call still goes through a top-level name and passes its live locals, only leaves get inlined, and safe-mode checks stay on field access and on `float` and `double` arithmetic (`fl+`).

### What threads cost a single thread

Thread support adds two things to every program, threaded or not: a monitor lookup on each `synchronized` entry and exit, and a check at each backward branch for a thread waiting to run. Measured against the same code without threads, a loop of 200,000 `StringBuffer.append`, `length` and `Hashtable.put` calls went from 377 ms to about 440 ms, a 20-million-step counting loop from 392 ms to about 420 ms, and `Bench` from 1.85 s to 1.86 to 1.90 s. Those numbers predate the monitor changes above, and the monitor lookup they blamed, never profiled at the time, is gone.

### What calling a jolt fn costs Java

Each call Java makes into one of your fns runs inside an exception handler, the one that turns a jolt error into a `RuntimeException` Java can catch ([calling-java](calling-java.md#exceptions)). Until an error is raised, the handler is only set up, and the jolt side converts nothing. `Collections.sort` on 200,000 integers with a jolt comparator makes 2,855,207 calls. It took 0.73 to 0.80 s without the handler and 0.82 to 0.88 s with it, in alternating runs: about 30 ns of the roughly 270 ns each call costs.

A method of a class `define-class` made costs about the same as a fn. The same sort through a `Comparator` class took 1.0 s in each of three runs, alternating with a plain fn comparator at 1.03 to 1.09 s, on a machine with a load average near 7, so both numbers are higher than the ones above.

### What method handles cost

A method handle call goes through the runtime's handle table rather than straight to the method. In a loop of a million calls to a static `add(int, int)` (2026-11-06, a loaded machine), `invokeExact` took 59 ns. `invoke` with boxed `Object` arguments took about 0.75 µs, most of it boxing through `Integer.valueOf` and unboxing through a virtual call. A direct call to so small a method is compiled into the loop and costs about 1 ns. `invokeExact` converts nothing, since its type must be the handle's, and that took it from 90 ns to 59. A call site with a bootstrap of its own is linked once, on its first call.

Evaluating `handles.ss` from source added about 20 ms to every start when method handles went in. With the runtime compiled (`runtime.so`, above), that's paid only on a cold start or with the cache off.

### What file access costs

File natives call libc through Chez's foreign interface, so a read or write is one libc call plus copying between a Java `byte[]` and native memory, in 4 KB pieces for `java.io`. Writing a 4 MB file with `Files.write` took about 180 ms and reading it back with `Files.readAllBytes` about 145 ms, against 7 ms and 1 ms on the JVM. Reading it a byte at a time through a `BufferedInputStream` is slower still, because that loop is all generated code ([The generated code](#the-generated-code)).

`files.ss` is one of the larger runtime files, and evaluating it took about 40 ms per start until the compiled runtime made that a one-time cost.

### A framework loader's own work

With its classes cached, the Spring Boot fat jar still started 3 s behind the extracted jar. The gap was the launcher's own code, reading nested jars and defining the classes, where HotSpot spends 80 ms. A sampling profiler (`jolt prof`, [debugging](debugging.md#sampling-a-run)) put the time in five places, and these fixes took a warm fat-jar start from 6.7 to 5.5 s on the same cache:

- **The `Unaligned` accessors.** Every `ByteBuffer` read and write on a `byte[]` goes through `Unsafe.getIntUnaligned` and the rest. HotSpot intrinsifies those, while the JDK's Java fallback does a native call per byte plus the assembly, under a `ScopedMemoryAccess` wrapper with a `try`/`finally` of its own. Both layers are overridden (`memory.ss`): a `byte[]`'s bytes are read from its vector directly, in either byte order, and native memory through one `foreign-ref`. A loop of `getInt` and `getShort` on a heap buffer went from over 500 ns an iteration to 69.
- **Copies between arrays and native memory.** Every byte a file, socket or zlib stream moves crosses as a `foreign-ref` or `foreign-set!`, and at jolt's optimize level those are procedure calls with argument checks. The unchecked `#3%` forms are 17 times faster (29 ns to 1.7 ns a byte, measured), and the copies use them through `jbytes-from-native!` and `jbytes-to-native!` in `arrays.ss`, four bytes a turn. `Unsafe.copyMemory` between two arrays copies in one pass, backwards when the ranges overlap, where it built a temporary vector first.
- **String concatenation.** `jconcat` built every result as a list of UTF-16 code units from a recipe it re-parsed on each call. The recipe is parsed once per call site. When every piece is Latin-1 (a `String` with coder 0, a literal below U+0100, which is nearly always), the result's bytes are copied straight from the pieces, and anything else takes the code-unit path. Spring's launcher concatenates a URL per class.
- **`Reference.refersTo`.** The native looked the referent's slot up by class and field name on every call, and the loader's soft-reference caches call it a lot; the slot is looked up once.
- **Cached units.** A method's unit was compiled from `(define |name| (lambda ...))`, and a top-level `define` compiled to a port carries the expander's record of the binding (`$sc-put-cte`, a syntax object with its ribcage): 15% of a unit's bytes and about a fifth of its load time. It's `(set-top-level-value! '|name| (let ([|name| ...]) |name|))` instead, the `let` keeping the code name stack traces read. The 18,000 units a warm Spring start loads took 785 ms before and 683 after.

What remained, measured on the same run: thawing the 2,584 class entries the launcher's loader defines (795 ms of parsing 20 MB of edn text, half of it vtables that mostly repeat the superclass's), loading the units (683 ms, Chez's own fasl reader at about 80 MB/s), the defining hook's rest (210 ms), and about 1.5 s in the loader's Java code itself. That last part is spread thin: inflating, `String.equals` and `indexOf`, hash codes, Spring's `ZipString.compare`.

A Chez fasl blob per entry would read seven times faster than the edn text, but jolt's keywords come back from it as different objects, so the entry format stays edn. Spike 73 split each entry in two instead, the map and its vtable, and a thaw leaves the vtable packed until something reads it, which a restored class never does. Thawing fell to 485 ms and the warm fat-jar start from 5.45 to 4.88 s (three alternating runs each, same cache). Spike 74 did the same for the methods list, a quarter of the text. Thawing fell to about 250 ms and the start by another half second (main 5.0 to 5.3 s against 4.5 to 4.6, under a load of 5). What remains of an entry is its fields, layout, dependencies and cached-method index, all read at restore time.

Spike 75 profiled what was left of the loader's own Java at a 1 ms interval. `String.hashCode`, `equals` and `indexOf`, the three HotSpot intrinsifies, were 0.2 s of a 4.5 s start as the JDK's Java loops. They're overridden with the same loops in Scheme over the arrays' vectors (`ArraysSupport.vectorizedHashCode` for every basic type the JDK hashes there, `StringLatin1.equals` and `indexOfChar`). On a 70-character string a micro-benchmark has `equals` going from 740 to 350 ns and `indexOf` from 500 to 230 ns, the JVM at 9 and 12. `StringOpsCheck` pins the three against the JVM.

### Byte arrays

Until December 2026 every array was a Scheme vector of eight-byte words, so a `byte[]` took eight times its size and every string scan, comparison and copy walked words. Strings pay that too, since a `String`'s characters live in a `byte[]`. A `byte[]` or `boolean[]` now holds a bytevector, one signed byte each. Generated code reads and writes it with Chez's bytevector operations, and the runtime's byte paths use the bulk ones: `System.arraycopy` and `clone` go through `bytevector-copy!`, `StringLatin1.equals` through `bytevector=?`, concatenation copies each part's bytes in one call, and `Unsafe` and the `ByteBuffer` views read a whole value at the byte offset instead of assembling it a byte at a time. In a micro-benchmark against the vector form, alternating runs at a load of 8, `Arrays.copyOfRange` of 4 KB went from 4670 to 365 ns (HotSpot 230), `String.equals` on 95 characters from 83 to 22, concatenating three parts from 170 to 93, and `String.compareTo` from 169 to 71. A warm PetClinic started in 14.2 and 13.7 s against 16.5 and 14.8 s in two alternating pairs, with the same peak RSS. `ByteArrayCheck` takes `byte[]` and `boolean[]` through the bytecodes, `arraycopy`, `Arrays`, reflection, `ByteBuffer` views, VarHandles, a heap memory segment, the data streams, charsets and the checksums, against the JVM.

The record's old `jarr-vec` accessor still serves every other array, and it raises when it meets a bytevector, so runtime code that reads a byte array as a vector fails loudly rather than reading the wrong memory through an unchecked access.

Two more of HotSpot's intrinsics turned up in December 2026, when a micro-benchmark set champaca's costs beside HotSpot's for the operations at the top of PetClinic's profile. `StringLatin1.indexOf` over a substring, behind `String.indexOf(String)` and every jar URL's search for `!/`, ran its Java loop. `ArraysSupport.vectorizedMismatch` was worse. It sits behind `Arrays.equals` and `mismatch` for primitive arrays, `String.compareTo`, and `MemorySegment` and `ByteBuffer` mismatch, and it reads a long at a time, which here is eight bytes assembled one by one. Both are Scheme loops now (`natives-misc.ss`, `memory.ss`). `vectorizedMismatch` compares elements directly when both sides are arrays of the width it was asked for, and goes through the `Unsafe` accessors an element at a time otherwise, off-heap memory included. Under a load of 13, `compareTo` on two 95-character strings went from about 2850 ns to 180, `Arrays.equals` on 64 bytes from 810 to 110, `indexOf("!/")` from 82 to 52, and `new URL` on a nested jar URL from about 3600 to 2800 (HotSpot: 5, 3.5, 2.8 and 285). In a warm PetClinic start, run alternately against main at a load of 9, the loader's own Java went from 7.06 to 6.51 s and "Started" from 17.9 to 16.7 s; one pair proves little at that load, so read it as a direction. `MismatchCheck` covers both against the JVM, every primitive type and every length up to past a long's width included.

The byte loops behind `Arrays.hashCode(byte[])`, `String.hashCode` and `String.indexOf(char)` went one byte a step. Since 2026-12-13 the hash takes four bytes a step, as 31⁴h + 31³b₀ + 31²b₁ + 31b₂ + b₃, which stays well inside a fixnum, so it wraps to an int once per four bytes. `indexOf(char)` reads aligned 32-bit words, still fixnums, and XORs each with the character repeated in every byte. The result has a zero byte exactly when the character is in that word, and one borrow test finds that, so only the word that holds it is read byte by byte. On a 151-character jar URL, hashing went from 245 to 86 ns and an `indexOf` that doesn't match from 107 to 77 (HotSpot 10 and 8). About 17 ns of the `indexOf` is the call itself, measured with a match at index 0. A warm PetClinic start didn't measurably move: six alternating runs each had medians of 14.89 s on main and 14.73 s with the change, with single runs from 14.0 to 18.4 s at a load of 5 to 11. `ByteLoopCheck` checks every length remainder, start offset, negative and Latin-1 bytes and a match at each position against the same loops written in Java.

The sampler overstates `JarUrlConnection.connect`. It delivers a sample where interrupts come back on, and a throw passes through `dynamic-wind`, so the not-found throws in `connect` collect samples that belong elsewhere. Timed directly on PetClinic's nested jars (2026-12-13), a `connect` that misses takes 0.4 to 0.8 µs against HotSpot's 0.3. A hit is slower, about 14 µs against 1.2, and almost all of it is `getJarEntry`: the launcher's `ZipString` compares a name through `CharSequence.charAt`. That call now takes the `String.charAt` fast path too (below), but it was a small part of the hit: re-timed 2026-12-17, a hit went from 13.2 and 14.7 µs to 12.2 and 11.7. In the inclusive profile the jar URL path is `URL.openConnection` 20% and `connect` 10%, and most of it is string work on long URLs: `indexOf`, `hashCode` and `URL.<init>`.

The rest of that profile is the launcher's own logic, spread thin (zip header reads, URL parsing), and two fixed costs. One is `BigDecimal`'s class initialization, 0.1 s of `BigInteger` squaring whose 64-bit products are bignums here: 145 ms, then 46 ms after spike 84's [long arithmetic](#long-arithmetic), and 24 ms after spike 85, against 57 ms for spike 84's code in the same runs. The other is inflating, where every byte crosses between a vector and native memory.

`jolt test` checks the accessors with `UnalignedCheck`: every alignment and both byte orders on heap and direct buffers, writes through the same paths, the views, and a closed arena's buffer throwing as on the JVM.

### Strings and array copies

A benchmark of plain string and array operations (2026-11-14, M1 Pro, jolt 0.8.27) found each one 10 to 200 times slower than HotSpot, with most of the time in three places.

- **`String.charAt`, `length` and `isEmpty` were calls.** `charAt` is five Java calls before the byte is read: `isLatin1()`, `StringLatin1.charAt`, `checkIndex` and two in `Preconditions`. HotSpot intrinsifies it. A call site that names one of the three methods on `String` does the work in line (`strings.ss`): an index in range reads the byte, or the two of a UTF-16 unit, and anything else calls the method itself, so an exception, its message and its stack trace are still the JDK's. The methods aren't overridden. A call through `CharSequence`, as `java.util.regex` and Spring Boot's launcher make, does the same for a String receiver and dispatches as before for any other, a `StringBuilder` or null included. Summing the characters of a 110-character String through `CharSequence` went from 2.0 µs to 0.73 (HotSpot 0.12), and a regex `find` on it from 7.5 µs to 4.9 (HotSpot 0.83). A warm PetClinic start was faster in all six of six alternating pairs, by 0.1 to 1.5 s, with medians of 15.02 s before and 14.34 s after.
- **Loops in the runtime read vectors with checks.** The Scheme loops behind `String.equals`, `indexOf(char)` and `hashCode` check their range once and then read each element, and at jolt's optimize level the checked read cost most of a step. They use unchecked reads after the range check. `System.arraycopy` and `clone`, which copied element by element the same way, use Chez's `vector-copy!` and `vector-copy`.
- **Concatenation with a number.** `"n" + i` turned the `int` into a Scheme string with `number->string`, looked its recipe up in a weak table, and found the `String` class and the `byte[]` element type by name for the result. The recipe is parsed when the call site is translated. An `int` or `long` goes to the runtime as the number, its digits are written straight into the result's bytes, and the class and element type are looked up once.

| Operation | Before | Now | HotSpot |
|---|---|---|---|
| `s.charAt(i)` in a loop, Latin-1, an iteration | 17.2 ns | 6.4 ns | 0.3 ns |
| the same, UTF-16 | 21.8 ns | 6.8 ns | 0.3 ns |
| `s.length()` in a loop, an iteration | 5.7 ns | 3.7 ns | under 0.1 ns |
| `StringBuilder.append(char)` | 34.9 ns | 24.1 ns | 1.8 ns |
| `"hello" + i` | 371.8 ns | 77.7 ns | 7.4 ns |
| `equals`, two equal strings of 1000 chars | 2133 ns | 516 ns | 16 ns |
| `indexOf(char)` over 1000 chars, not found | 1637 ns | 514 ns | 18 ns |
| `System.arraycopy`, 16 bytes | 49.4 ns | 18.6 ns | 1.5 ns |
| `System.arraycopy`, 1024 bytes | 2825 ns | 693 ns | 14 ns |
| `Arrays.copyOfRange`, 1000 bytes | 3225 ns | 1153 ns | 73 ns |
| `clone` of 1024 bytes | 2729 ns | 743 ns | 30 ns |

The loop itself costs about 2 ns an iteration here, which is most of what's left in the first three rows. A `byte[]` is a Scheme vector with one word per byte, so copying 1024 bytes moves 8 KB, and that sets the floor for the copy rows. `StringBuilder.append(String)` (73 ns), `append(int)` (99 ns), `substring` (171 ns) and `trim` (90 ns) didn't move: they are chains of small Java methods, and the cost is the calls.

`StringOpsCheck` covers every index of Latin-1 and UTF-16 strings and the out-of-range messages, `ConcatCheck` numbers of every digit count next to every kind of text, and `ArrayMoveCheck` overlapping copies in both directions for each element kind.

### Allocation, boxing and calls that see many classes

The same kind of benchmark for the basics (calls, field access, `new`, boxing, the collections) on 2026-11-14 showed where the rest of a collection call goes.

- **`new` called two library procedures.** An object is a record holding its class and a vector of slots copied from the class's template. The record's constructor had a protocol, which makes it a closure called for every allocation, and the template was copied with `vector-copy` by name. At jolt's optimize level a Chez library procedure called by name checks its arguments and isn't open-coded, where `car` or `vector-ref` is. `make-jobj` is a macro over the record's own constructor and the copy is `#3%vector-copy`; array allocation uses `#3%make-vector` after its length check. Everything that allocates gains from it: `substring`, `trim`, `StringBuilder`, every collection.
- **Boxing.** `Integer.valueOf` and the other boxes' `valueOf` are done at the call site (`inline.ss`). A value in the box's cache still goes to the method, so two boxes of a small value are the same object. Any other is allocated in line with its value stored, which is all the constructors do. `Integer`'s cache can be widened by a property, so its upper bound is read from `IntegerCache.high` once that class has initialized.
- **Range checks.** `Objects.checkIndex`, `checkFromToIndex`, `checkFromIndexSize`, the `Preconditions` methods under them and `Objects.requireNonNull` are tested in line. HotSpot intrinsifies the checks too. A failing test calls the method itself, so the exception and its message are the JDK's.
- **Lambdas.** Each evaluation of a lambda expression or method reference allocates an object of the site's own class (`LambdaMetafactory`, [how it works](how-it-works.md)). That class was looked up by its name in the class table every time, which hashes and compares the whole name. Since 2026-12-12 the site keeps the class in a cell of its own after the first lookup, as `new` does, so a capturing lambda and a method reference together take 40 ns instead of 205, against under 1 ns on HotSpot. Spring Boot's jar reader creates one for each read, and these lookups were about 4% of a warm PetClinic start's samples. Over six alternating warm runs each its median Started time went from 14.48 to 14.16 s, which is about the spread between two runs.
- **A call site that sees many classes.** A site keeps the last receiver class with the procedure found for it. When another class arrived, the lookup was a vtable probe, `top-level-value` (14 ns) and a probe of the not-yet-compiled stubs. Each class keeps the procedures found for it by method key, compiled ones only, so a repeat is two probes. Interface calls over eight classes in turn went from 204 to 106 ms for four million calls.

| Operation | Before | Now | HotSpot |
|---|---|---|---|
| `new` and a constructor | 12.5 ns | 7.6 ns | 0.2 ns |
| box and unbox an `int` above 127 | 13.6 ns | 7.6 ns | 0.2 ns |
| `ArrayList.get` | 13.7 ns | 11.9 ns | 0.7 ns |
| `ArrayList.add` | 39.6 ns | 29.5 ns | 4.2 ns |
| `HashMap.get` | 31.8 ns | 25.8 ns | 1.9 ns |
| `HashMap.put` | 92.6 ns | 65.9 ns | 9.2 ns |
| `substring` | 173.7 ns | 82.8 ns | 8.8 ns |
| `trim` | 91.4 ns | 56.3 ns | 9.5 ns |
| `StringBuilder.append(String)` | 74.0 ns | 46.1 ns | 5.3 ns |

Each figure includes the benchmark's loop, about 2 ns an iteration. The string rows start from the numbers before the section above.

What the benchmark showed and nothing here changes: a plain call costs 1.5 to 3 ns and a lambda call 7.

### Entering a try block

Entering a `try` block took a one-shot continuation, a handler pushed on Chez's handler stack, and a `dynamic-wind` to pop the handler however the region ended. A `synchronized` block pays the same entry plus the monitor. The `dynamic-wind` was about 7 ns of it, and `jtry` now pops the handler itself when the continuation returns, either with the body's value or with the thunk a caught exception escapes with. Any other way out of the region passes through something that restores the stack on its own: an outer `jtry`, or the `parameterize` inside Chez's `with-exception-handler` and `guard`, which the launcher, the thread body and jolt's `try` use.

On the same benchmark (2026-11-14, median of three runs, interleaved with main, load average 6 to 7):

| Operation | Before | Now | JVM |
|---|---|---|---|
| A `try` block with a call | 26.0 ns | 19.0 ns | 0.2 ns |
| A `synchronized` block | 44.0 ns | 35.8 ns | 10.2 ns |

HotSpot's `try` costs nothing until something is thrown, because it finds the handler from a table of pc ranges. Doing that here would mean marking every point where Scheme code calls into Java, so it's left for now. `TryCheck` covers leaving a region every way it can be left, including a throw after an inner region caught and catches inside a lambda the JDK calls.

`Arrays.fill` is one of these call-site forms too. A whole array is one `vector-fill!` and a range a loop of unchecked stores, where the JDK's loop paid an indexed store per element and, for a reference array, an array-store check per element; the value is checked once here. A null array, a bad range or a value the array can't hold goes to the JDK's method, so `Arrays.rangeCheck`'s messages and frame are unchanged. Filling 1,024 elements: `int[]` 1,422 to 557 ns, `Object[]` 3,570 to 1,612 ns (HotSpot 203 and 871 ns). `ArrayFillCheck` covers every element type, whole and over a range, and each case that reaches the method.

`RangeCheckCheck` has every check in and out of range, directly and through the collections and strings built on them; `BoxCheck` the identity of cached and fresh boxes for each type; `PolyCallCheck` one site calling twelve classes, in order, reversed and interleaved.

### `Class.isInstance` and `isAssignableFrom`

A subtype question that didn't come from a type test in the code, such as `Class.isInstance`, `Class.isAssignableFrom` or a method handle's type check, walked the class's superclasses and interfaces comparing names. Clojure's compiler asks `isAssignableFrom` while it emits constants (`Compiler$ObjExpr.constantType`). Each class now keeps the set of every name it answers to: its own, its superclasses' and all their interfaces'. The set is built from the supertypes' own sets the first time something asks, so a question is one lookup. `isInstance` and `isAssignableFrom` also go through the per-class answers the type tests keep.

Eight million calls of each over eight interfaces and eight JDK classes (`AssignBench`, 2026-11-14):

| Operation | Before | Now | JVM |
|---|---|---|---|
| `isAssignableFrom`, 8M calls | 10,043 ms | 228 ms | 32 ms |
| `isInstance`, 8M calls | 9,739 ms | 158 ms | 24 ms |

On Clojure loading five libraries from source (above), peak memory didn't change (1003 against 1005 MB, the median of three warm runs), and the time didn't move outside the noise of a loaded machine, since `isAssignableFrom` was about 6% of that run's profile. `InstanceMemoCheck` asks both of them, and `instanceof` and `checkcast`, about fifteen kinds of object and class, twice over, against HotSpot's answers.

### Identity hashes

`Object.hashCode` and `System.identityHashCode` kept every object's hash in a weak table, so the first call was an insert into it and each later one a lookup. An object now keeps its hash in the field that holds its monitor, as a fixnum, and the monitor takes the hash over when the object is first locked. Asking again is a field read. Arrays and other values still use the table.

On the same benchmark (2026-11-14, median of three runs, interleaved with main, load average 6 to 11), `new Object()` and its `hashCode()` went from 61.0 to 11.3 ns. HotSpot took 65.2 ns on that row. `IdentityHashCheck` takes hashes before, inside and after locks, across `wait` and `notify`, on clones and arrays, and over 20,000 objects in an `IdentityHashMap`, and prints what HotSpot prints.

### Type tests on arrays

The per-class answers above covered objects only. An `instanceof` or `checkcast` that met an array built the array's class name with `string-append` and walked `class-assignable?`, which takes the element apart with `substring`, on every test. Clojure meets arrays at its busiest sites: `PersistentHashMap.cloneAndSet` casts a cloned `INode[]`, and `ArraySeq`'s constructor tests for `Object[]`. Together they had at least 5% of the samples of the warm Clojure run from source in that path. An array now answers the same way an object does, from a weak table keyed by its element descriptor, which is one interned string for every array of a type.

`ArrCast` (2026-11-14):

| Operation | Before | Now | JVM |
|---|---|---|---|
| An array `instanceof` | 147.9 ns | 9.4 ns | 1.9 ns |
| Clone of an `Object[]` and its cast | 267.5 ns | 53.2 ns | 12.9 ns |

The Clojure run went from 8.53 to 8.31 s warm (median of three, interleaved, load average 5 to 7), with the same peak memory and output. Most of its time is the compiler itself running. `ArrayTypeCheck` tests fifteen kinds of value, arrays of objects, interfaces, primitives and nested arrays among them, against eleven array and interface targets, three times over and in reverse order, and prints what HotSpot prints, failed casts included.

### Constants from the constant pool

An `ldc` of a class (`Foo.class`) found the class by hashing its name into the class table every time the instruction ran, and an `ldc` of a string hashed the literal's whole text into the intern table. In a profile of Clojure loading five libraries from source they were 72 and 31 of 3551 samples, about 3% together. The JVM resolves a constant-pool entry once and keeps the result. Each `ldc` site here now keeps what it resolved in its inline-cache cell, the class's mirror or the interned `String`. A class that fails to load isn't kept, so the next run of the instruction throws again, as `LinkCheck`'s "ldc again" row checks.

`Ldc` (2026-11-14): `ArrayList.class` read in a loop went from 180.0 to 2.9 ns, and a string literal from 45.9 to 2.8 ns. `LdcCheck` checks the identities: the same literal from two methods, a lambda and `intern()` is one object, and a class constant is the `Class` that `forName` returns, on each of three passes.

### Finding a class without its name

After `ldc`, a profile of Clojure loading libraries from source still showed class names being hashed. `getClass()` took an object's class record, wrote out its name and hashed that back into the class table to find the same record, and for an array built the name first with `string-append`. It now answers the record, and an array's class comes from a weak table keyed by its interned element descriptor.

`Reflection.getCallerClass`, which `Class.forName` and every other caller-sensitive method call, built the whole Java stack, with each frame's full name written out, and then took the second frame. It now walks the continuation only until the frames it needs are final: an inlined callee or a block frame merging into its method can change only the frame added last. Every stack walk also looked up each frame's parsed name by hashing its text; the code name is the same string object on every walk, so a weak table keyed by that object answers first.

| Operation | Before | Now | JVM |
|---|---|---|---|
| `getClass()` on an object | 48.3 ns | 6.6 ns | 1.2 ns |
| `getClass()` on an array | 70.6 ns | 9.9 ns | 1.1 ns |
| `Class.forName`, 10 frames deep | 4.4 us | 1.7 us | 0.33 us |
| `new Throwable`, 20 frames deep | 1.17 us | 1.10 us | 0.52 us |

The Clojure run itself didn't move (7.82 against 7.93 s warm, median of three, interleaved, load average 7 to 10): after `ldc`, these were under 1% of its samples. Code that asks `getClass` or `Class.forName` often, as frameworks and reflection do, is where it shows. `GetClassCheck` compares `getClass()` with literals and `Class.forName` for JDK, application and anonymous classes, arrays, a lambda's hidden class, a proxy and a class another loader defined, three passes each.

### Reflective calls

`Method.invoke` and `Constructor.newInstance` did their lookups by name on every call. They read the member's `clazz` and `slot` fields through `jfield-index`, parsed the descriptor, and built and interned the name of the procedure to call. Boxing the result did the same for `valueOf`, and unboxing an argument interned `intValue` and the like. A member now resolves on its first call to a small record: its class, its meta entry, its parameter and return types, and the symbols for its procedure and vtable key. Each later call reads that record. The record holds the symbol rather than the procedure, because a method compiled on first call replaces its global's value. The box classes' symbols are made once.

An access-checked call also asks `getCallerClass` for its caller. That walk read each frame's pending-call marker from Chez's inspector information to work out pcs and inlined callees. A caller class needs neither: an inlined leaf calls nothing but `Object`'s constructor, so it is never the caller. The walk for `getCallerClass` now reads class names alone.

| Operation | Before | Now | JVM |
|---|---|---|---|
| `Constructor.newInstance()` | 1,540 ns | 539 ns | 7 ns |
| `Constructor.newInstance(int, String)` | 2,006 ns | 818 ns | 14 ns |
| `Method.invoke()` | 1,925 ns | 691 ns | 10 ns |
| `newInstance()` after `setAccessible(true)` | 748 ns | 165 ns | |
| `invoke()` after `setAccessible(true)` | 1,075 ns | 234 ns | |

The access check is most of what remains, about 390 ns. `ReflectCacheCheck` runs the same `Method` and `Constructor` objects over several passes and receivers: an override chosen per receiver, private, package-private, static and interface methods, every primitive in and out, a wrong or null receiver, and an exception from inside, all as HotSpot answers.

### `Class.forName`

Its native, `forName0`, did all its work again on every call. It converted the name from a Java `String`, checked it, decided whether the loader was one of the JDK's own by walking the loader's class, and hashed the name into the class table. Then it asked whether that loader sees the class, which took several more name hashes: the class's defining loader, whether it comes from the class path, its module and its package. Measured from Scheme, those parts took 75, 140 and 245 ns of the native's 935.

Now a `String` it was given, usually a literal and so the same object every time, keeps its checked name and the class once found. After the boot layer is built, nothing a loader's answer depends on changes, so each class keeps that answer per loader. The loader test goes through its class's remembered answers. A failed lookup and a name that fails the checks aren't kept, so a class defined after a miss is found on the next call.

`forName0` went from 935 to 165 ns, and `Class.forName` from about 1,400 to 840 ns at any stack depth (HotSpot 330 ns). The rest is the JDK's Java around the native and `getCallerClass`. `ForNameCacheCheck` asks with the same `String` objects over three passes: through the boot, platform and app loaders in two orders, for arrays and for bad names, and for a class that is missing and then defined. It prints what HotSpot prints.

