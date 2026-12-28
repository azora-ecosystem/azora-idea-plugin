<p align="center">
  <img src="src/main/resources/icons/azora_logo.png" alt="Azora Logo" width="128" />
</p>

<h1 align="center">Azora Language Plugin for JetBrains IDEs</h1>

<p align="center">
  Official IDE plugin bringing <a href="https://azoralang.org">Azora</a> language support to
  <a href="https://www.jetbrains.com/idea/">IntelliJ IDEA</a> and
  <a href="https://developer.android.com/studio">Android Studio</a>.
</p>

<p align="center">
  <a href="https://azoralang.org">Website</a> &middot;
  <a href="https://docs.azoralang.org">Docs</a> &middot;
  <a href="https://book.azoralang.org">Book</a> &middot;
  <a href="https://code.azoralang.org">Playground</a>
</p>

---

## Features

### Highlighting

- **Azora's own palette**, shared with the [playground](https://code.azoralang.org): bold keywords, purple macros,
  teal types, colored string interpolation and escapes, wavy diagnostics. Every category has a light and a dark
  default and is overridable under **Editor | Color Scheme | Azora**. Realm-qualified paths such as `ide::editor`
  are styled as complete paths, not just their first segment.
- **Macros are discovered, not hardcoded.** A name is a macro because a `macro @name`
  declaration in your project, the SDK, or a dependency says so.
- **Associated types are distinct.** Declarations such as `assoc Item` and every
  use of that associated type receive the dedicated teal semantic role from AZLS.
- **Smart casts** are highlighted for the extent of the narrowing (`if x is T` and `when` arms).

### Code intelligence

- **Completion** that follows context: real members after `.` and `::`, project declarations, and keywords only once you start a word.
- **Live templates** for current declaration forms (`func`, `react func`, `react ctor`, `pack`, `spec`, `annot`, `macro`, `test`, …).
- **Go-to-declaration**, **quick documentation**, and semantic tokens
  come from the same versioned AZLS source snapshot.
- **Native diagnostics** use the configured SDK's protocol 1 analyzer on isolated snapshots, including unsaved edits.
  The editor follows transitive path dependencies, cached Git revisions and matching vendor snapshots.
  The bundled AZLS supplies diagnostics if the graph is unavailable, exceeds the snapshot limits or the compiler cannot respond.
  Matching quick fixes require the current document version.
- **AZLS runs out of process.** The plugin ships a pinned JVM AZLS and standard-library sources
  for completion, diagnostics, and navigation.
- **Structure view**, **folding**, **brace matching**, **commenting**, and **indentation**.

### Projects and running

- **`.azon` support**: syntax highlighting, validation, automatic indentation, code-style settings, and Reformat Code for AZON manifests and data files, including checks that
  declared targets exist and that dependency paths resolve.
- **Project templates**: executable, library, and multi-module workspace, each scaffolded with AZON manifests,
  sources, and a test block.
- **Run gutter icons** on `func main` (including `async`/`react` forms) and every `test` block, plus one run configuration per target
  declared in your manifests.

### Native diagnostics and Azora Engine

Choose a native compiler that supports your Engine revision under **Settings | Languages & Frameworks | Azora**.
The SDK field accepts an installed SDK or the root of a compiler checkout containing `build/release/azora`.
The optional Engine directory points at the checkout containing `packages/azora-engine`.

- A declared dependency takes priority. For standalone imports the plugin also checks the configured Engine directory, `AZORA_ENGINE_HOME`, nearby checkouts and a single Studio installation.
- Git dependencies use the revision recorded in the project or enclosing workspace's `azora.lock`. Run `azora fetch` to populate the cache if necessary. Editor analysis never fetches packages, builds the project or changes lockfiles.
- Local packages take precedence over `vendor/packages`. The vendor fallback requires matching lockfiles. Run the compiler with `--vendored` for full vendor integrity checks.
- Open Azora buffers override disk content. Analysis is cancellable and limited to two concurrent native processes, 8,192 entries and 32 MiB of library sources per snapshot.

### Run and test

- Set **Settings | Languages & Frameworks | Azora** to your installed SDK or compiler checkout.
- Choose **interpret**, **native** or **web-wasm**. Native projects use `azora run --project`.
  Standalone native programs and WebAssembly programs use watch mode. Stop them in the Run tool window.
  LLVM needs a working Clang toolchain and WebAssembly uses Node.js.
- Choose **Test blocks** to run with `--strict`. The test gutter passes the quoted test name
  to `--filter`. The compiler matches substrings, so overlapping names can select multiple tests.

## Requirements

- [IntelliJ IDEA](https://www.jetbrains.com/idea/) 2025.3+ or [Android Studio](https://developer.android.com/studio) based on platform build 253 or later
- [Azora SDK](https://azoralang.org) installed (for run configurations)
- Azora language 0.1

## Release notes

### 0.1.4

- Native diagnostics for projects with external libraries, Git and vendored packages, and Azora Engine.
- Refresh diagnostics after editing dependency sources and configuring the SDK.

### 0.1.3

- Adds native SDK diagnostics, filtered tests, hot reload, and SDK settings for existing projects.
- Restores editor documents when AZLS reconnects and handles current receiver declarations and AZON syntax.
- Checks all three project templates with the native compiler in CI.

### 0.1.1

- Fix indentation when moving code with Cut and Paste.
- Align multiline modifier chains in named arguments and `when` branches.

### 0.1.0

- Bundles AZLS and the standard library from the Azora 0.1 development branch.
- Improves completion, auto-import edits, and navigation to declaration names.
- Highlights keyword-spelled members such as `studioTheme.error` according to their use.
- Uses the same indentation rules at Enter and during Reformat Code.

### 0.0.9

- Replaced in-plugin semantic analysis with a thin standard-LSP client for AZLS.
- Added versioned diagnostics, code actions, semantic tokens, completion, hover, and definition requests.
- Added bounded server restart and editor document lifecycle synchronization.
- Added the teal `associatedType` semantic role.

## Installation

### From source

```bash
git clone https://github.com/azora-ecosystem/azora-idea-plugin.git
cd azora-idea-plugin
git clone https://github.com/azora-ecosystem/azora-lang.git .azora-compiler
git -C .azora-compiler checkout 568c55fc8c572b8bb88fb78e07d55d0a18e848eb
(cd .azora-compiler && ./gradlew :azls:fatJar)
git -C .azora-compiler worktree add --detach ../.azora-native 6ba479ae86da1dafa34f2779dc6bde7d01fa1108
make -C .azora-native -j 4 BUILD=release
git clone https://github.com/azora-ecosystem/azora-engine.git .azora-engine
git -C .azora-engine checkout 46da3ad29410e83fd592aec0a49f17dafa515136
export AZORA_TEST_ENGINE="$PWD/.azora-engine"
AZORA_NATIVE_BIN="$PWD/.azora-native/build/release/azora" ./gradlew build buildPlugin verifyPluginStructure
```

The plugin zip is in `build/distributions/`. Install via **Settings | Plugins | Install Plugin from Disk**.
`AZORA_COMPILER_DIR` overrides the JVM AZLS checkout. The native SDK is separate.
The integration tests also detect `../azora-lang/build/release/azora` and skip native-only cases if no binary is available.

## Getting Started

1. Install the plugin
2. **File > New > Azora Project** (or use the New Project wizard)
3. Choose **Executable**, **Library**, or **Multi-module workspace**
4. Set your Azora SDK path (e.g. `~/.azoralang`)
5. Start coding in `.az` files

Run configurations are generated from the targets your manifest declares. Editing a manifest shows a banner
offering to re-read it.

## Project structure

A single package:

```
my-project/
  azora.azon           # project name, entry relative to src, targets, dependencies
  src/
    main.az            # entry point
```

A workspace:

```
my-workspace/
  workspace.azon       # members
  packages/
    my-core/
      package.azon     # kind: "lib"
      src/core.az
    my-app/
      azora.azon       # project, depends on ../my-core
      src/main.az
```

`dependencies` is what tells the IDE where a package's sources are, so its types, functions, and macros resolve
across the workspace:

```azon
dependencies: {
    my-core: { path: "../my-core" }
}
```

Legacy `azora.toml` projects are still read.

## Links

| Resource | URL |
|----------|-----|
| Azora Website | [azoralang.org](https://azoralang.org) |
| Documentation | [docs.azoralang.org](https://docs.azoralang.org) |
| The Azora Book | [book.azoralang.org](https://book.azoralang.org) |
| Source Code | [code.azoralang.org](https://code.azoralang.org) |
| IntelliJ IDEA | [jetbrains.com/idea](https://www.jetbrains.com/idea/) |
| Android Studio | [developer.android.com/studio](https://developer.android.com/studio) |

## License

Licensed under the [Apache License 2.0](LICENSE).

Copyright 2026 AzoraLabs.
