# smithy-export-constraints

A [Smithy build plugin](https://smithy.io/2.0/guides/building-models/build-config.html) that walks shapes carrying constraint traits (`@length`, `@range`, `@pattern`) and emits their values as a single TOML file. Downstream consumers (Rust services, TypeScript clients, etc.) load the TOML at runtime — keeping smithy as the single source of truth for cross-cutting limits without forcing every consumer to depend on smithy's tooling.

## Usage

### 1. Build and publish locally

```sh
gradle publishToMavenLocal
```

This installs the plugin JAR into `~/.m2/repository/dev/giantcow/smithy/smithy-export-constraints/0.1.0/`.

### 2. Reference from `smithy-build.json`

```json
{
  "version": "2.0",
  "maven": {
    "dependencies": ["dev.giantcow.smithy:smithy-export-constraints:0.1.0"]
  },
  "plugins": {
    "export-constraints": {
      "namespacePrefix": "dev.giantcow.",
      "outputFile": "constraints.toml"
    }
  }
}
```

Add `mavenLocal()` to your smithy build's repositories if it isn't already implicit.

### 3. Run smithy build

```sh
smithy build
```

The TOML lands at `build/smithy/<projection>/export-constraints/constraints.toml`.

## Settings

- **`namespacePrefix`** (string)
  - Default: `""`
  - Filter shapes by namespace prefix. Empty means "all project namespaces" — prelude (`smithy.api`, `smithy.framework`, `aws.*`) is always excluded. With a non-empty value, only namespaces whose name \_starts with\_ the prefix are kept; use a trailing dot (e.g. `my.namespace.`) to scope cleanly to a tree.
- **`outputFile`** (string)
  - Default: `"constraints.toml"`
  - Filename written under the plugin output dir.

## Output format

```toml
# from dev.giantcow.miruba.channels#ChannelName (@length)
[ChannelName]
length_min = 3
length_max = 1024

# from dev.giantcow.miruba.channels#ChannelId (@pattern)
[ChannelId]
pattern = "^ch_[A-Za-z0-9_~\\-]{21}$"

# from dev.giantcow.miruba#PageSize (@range)
[PageSize]
range_min = 1
range_max = 50
```

Each TOML table is one constrained shape; the comment above it points back to the fully-qualified shape ID and the trait(s) sourced from it.

## Collision behavior

TOML table keys are _simple_ shape names by default. If two constrained shapes share a simple name across namespaces (e.g. `one#Name` and `two#Name`), the plugin fails the build with a message that names both shape IDs and points at the override trait below.

### Disambiguating with `@exportConstraitName`

This plugin ships a custom smithy trait,
`dev.giantcow.smithy.exportconstraints#exportConstraitName`, that overrides the TOML key for a single shape. Apply it to one of the colliding shapes:

```smithy
$version: "2"

namespace example.users

use dev.giantcow.smithy.exportconstraints#exportConstraitName

@exportConstraitName("UserName")
@length(min: 1, max: 64)
string Name
```

```smithy
$version: "2"

namespace example.companies

@length(min: 3, max: 64)
string Name   // emits as `[Name]` (default)
```

Output:

```toml
# from example.companies#Name (@length)
[Name]
length_min = 3
length_max = 64

# from example.users#Name (@length, @exportConstraitName)
[UserName]
length_min = 1
length_max = 64
```

The trait is selectable on any `simpleType` shape. Two overrides that resolve to the _same_ string also collide and fail the build — the override gives you a unique key, not blanket permission to clobber.

The trait file is auto-discovered by smithy via `META-INF/smithy/manifest` in the plugin JAR; no extra wiring is required in your `smithy-build.json`. Just `use` the trait in any model file that needs it.

## Supported shape types

`string`, `byte`, `short`, `integer`, `long`, `float`, `double`, `bigInteger`, `bigDecimal`, `blob`, `timestamp`. Aggregates (structures, lists, maps, services, operations) are skipped — their constraint traits are about composition, not standalone values worth exposing as standalone constraints.

## Development

```sh
gradle test           # run unit tests
gradle build          # compile + test + jar
gradle publishToMavenLocal   # install for use from a local smithy-build.json
```
