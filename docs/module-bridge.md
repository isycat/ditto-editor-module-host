# Modules with a part in another runtime (ModuleBridge)

A module's interface is common code and runs in the host; its heavy part (a JVM-only
compiler, a native-only solver) stays in its own runtime behind a service the declarations API names. The host's
`ModuleBridge` starts that runtime and carries the calls. First case: a native host using dittoCODE's Kotlin analysis,
which needs the JVM.

## Measured first

A Kotlin/Native program on Linux that starts a JVM inside itself (the JNI invocation interface: `libjvm` by `dlopen`,
`JNI_CreateJavaVM`), loads a class and calls a static method with a string each way. JDK 21, cloud container, three
runs:

| Step | Time |
|---|---|
| `dlopen(libjvm)` | 2.6-3.4 ms |
| `JNI_CreateJavaVM` | 30-36 ms |
| class and method found | 2.1-2.4 ms |
| first call (loads what it uses) | 16-19 ms |
| each later call, a string in and out | 3.5-4.2 us |
| memory (RSS) | 3 MB before, 49 MB after |

So a JVM part costs about 50 ms and 46 MB once, when the first module that needs it starts, and microseconds a call
after. The bridge starts it on first use, never at the host's start, so a native host with no JVM module pays nothing.
The Kotlin compiler's own start (its classes, its first analysis) dominates either way, as it does in the JVM host.

## Design

- **Declared.** A module declares a service as an interface in common code (`editor-module-api`, no Compose), with
  `suspend` calls whose arguments and results are data. It names where the service's implementation lives:
  `ServicePart.Jvm(classPath, implementation)`, `ServicePart.Native(library, entry)`, or `ServicePart.Server(url)`
  for the browser. A browser build of a module whose part is JVM or native, with no server, fails at build time.
- **Carried.** One call shape crosses: `call(service, method, bytes) -> bytes`, a message the service's codec writes
  and reads, written once in common code beside the interface (client stub and dispatcher). Kotlin/Native has no
  dynamic proxies, so the codec is plain code, not reflection.
- **Adapters, one per pair of runtimes, in `editor-module-host`:**
  - native host, JVM part: the JVM started inside the process on first use (as measured), the module's jars on its
    class path, a `BridgeServer` (jvmMain) that finds the service's implementation and dispatches; calls on a JVM
    thread of the bridge's, never the interface's;
  - JVM host, native part: the library loaded on demand through JNA;
  - JVM host, JVM part, and native host, native part: the call made directly, no bytes.
- **Checked.** The API version as each module installs (`EditorModuleApi`), and the service's own version in its
  messages, so a part built against another version says so instead of misreading a call.
- **Calls at once.** A native host's calls run on the bridge's threads (as many as there are calls at once, up to
  64), each attached to the JVM as it first calls, and in the JVM on the thread that made them: a long call (an
  analysis) holds back no other (a completion).
  A call whose caller is cancelled is cancelled in the JVM too (`BridgeServer.cancel`, sent on a thread of its own),
  where its code next checks, and its caller waits for it no longer. A cancel that overtakes its call cancels it as it
  starts.
- **Lifetime.** The JVM lives until the host quits. Its threads run to the very end, and one may draw (a plugin's Java
  editor), so the host ends its process by `toolkit.shell.ProgramEnd.now()` in place of `exitProcess`: on Linux and macOS no library
  is cleaned up under them. `runEditor` does. A part that fails (an exception) returns the failure as a message
  the client throws as `ServiceFailure`, with the part's stack trace in its detail.

## Proof

dittoCODE's Kotlin checks as a service (`KotlinChecks`, in its module `ditto-ide-services`: files checked as one
module, each file's problems), implemented in the JVM over its Kotlin analysis (`JvmKotlinChecks`). One test,
`KotlinChecksTest` in common code, runs in the JVM (the part called directly) and as a native Linux program (a JVM
started inside it with ditto-ide's classes), and both give the same problems: a file with a type mismatch and an
unresolved name, and one of the repository's own files with none (dittoCODE 217a9e44, host 0.8.0).

Cloud container, one run each, the repository's file checked twice in a row: JVM 4.5 s then 0.36 s; native 0.92 s
then 0.26 s. The native run's first check is not comparable with the JVM's: the tests ran in another order, so the
compiler had already started for the other test. Calls after the first cost the check itself; the bridge's few
microseconds a call do not show.

The native host's code editor using it is the next step: today the native frame has no code editor.

## Built (12-09)

- `editor-module-api`, package `com.isycat.editormodule.services`: `ServiceCodec<S>` (`id`, `version`,
  `client(ServiceCalls)`, `dispatch(service, method, MessageReader, MessageWriter)`), `ServiceCalls`, `MessageWriter`
  and `MessageReader` (ints, longs, booleans, bytes, UTF-8 strings, lists), `ServicePart.Jvm(classPath,
  implementation)`, `ServiceFailure(message, detail)`. A codec is an `object`, found in the JVM by its class name.
- `editor-module-bridge` (every target): `ModuleBridge(javaHome, options).service(codec, part)`, options as a launcher gives a JVM (`-Xmx2g`, `-Dname=value`).
  - JVM: the implementation made with the module's class loader (or one over the part's jars it lacks), called
    directly.
  - Native (Linux, macOS, Windows): `JvmInProcess`, the JVM started on the first call, `BridgeServer.open([B)[B`,
    `call(IIJ[B)[B` and `cancel(J)V` reached through JNI's function table; the Java a terminal would run
    (`JvmLibrary`, the seam `jvm-in-process`: JAVA_HOME, else the first `java` on the path with a JVM beside it; on
    macOS also the newest in /Library/Java/JavaVirtualMachines).
  - Browser: a JVM part refuses, naming the service.
- A JVM host can call a native service through `ServicePart.Native(library, entry)`. A browser cannot load a
  desktop library. A native host links the same service implementation directly.

## Calling a native service from the JVM

Give `ModuleBridge.service` the common codec, an absolute path to the trusted library and its exported
entry point. The first call loads the library. Each call runs on the IO dispatcher. One function serves
one service and checks its id and version before dispatch. The native implementation owns its state and
must handle concurrent calls. A synchronous native call runs to completion even if its caller cancels.

The entry takes request bytes, their length and a callback that copies the result. The request belongs
to the caller and the reply to the library. Each pointer lives only during the call that supplies it.
See `NativeProbe.kt` for the Kotlin/Native export and `NativePartTest.kt` for the JVM caller. The test
loads the library built from this machine's native test compilation.

```c
typedef void (*Receive)(const unsigned char *data, int size);
void editor_bridge_test(const unsigned char *data, int size, Receive receive);
```

This interface carries service data. A document still needs a view in the host, with its input, focus,
save and undo routed to the document that owns them.
