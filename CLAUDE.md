# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Commands

Requires JDK 21 (set via `jvmToolchain(21)` in the conventions plugin).

```sh
./gradlew build                      # compile, test, detekt; app distributions land in app/build/distributions
./gradlew test                       # all tests (JUnit 4 + MockK)
./gradlew :core:test --tests 'com.munzenberger.feed.filter.RegexItemFilterTest'          # one class
./gradlew :core:test --tests 'com.munzenberger.feed.filter.RegexItemFilterTest.testName' # one method
./gradlew detekt                     # static analysis (per-module detekt-baseline.xml)
./gradlew :app:run --args="--mode ONCE path/to/feeds.yaml"   # run the CLI
./gradlew :sample-config:run         # regenerate sample-config/minimal.{json,xml,yaml} (writes to the working dir)
./gradlew dependencyUpdates          # report newer stable dependency versions
```

CI (`.github/workflows/pull-request.yml`) runs `./gradlew build test`.

## Project layout

Gradle multi-module build; shared Kotlin/detekt setup and the project `version` live in the
`buildSrc` convention plugin (`feed-buddy.kotlin-conventions`). Dependency versions are in
`gradle/libs.versions.toml`.

- `core` — the library (published to GitHub Packages). All feed logic lives here.
- `app` — thin Clikt CLI (`App.kt`) that wires `core` together and logs `FeedEvent`s to the console/file.
- `sample-config` — generates the sample config files from Kotlin `OperatorConfig` objects.

`Version.current` comes from the jar manifest's `Implementation-Version`, so it reads `SNAPSHOT` when not running from a built jar.

## Architecture (core)

Flow: `FeedOperator` → `FeedProcessorFactory` → `FeedProcessor` (one per feed) → `FeedSource` / `ItemRegistry` / `ItemFilter` / `ItemHandler`.

- **Operators** (`BaseFeedOperator`): load `OperatorConfig` from a `ConfigProvider`, reset the filter/handler
  factories, instantiate global (named) filters/handlers so feeds can reference them by `ref`, then build a
  `FeedProcessor` per `FeedConfig`. `OnceFeedOperator` runs them synchronously; `PollingFeedOperator` schedules
  them on a `java.util.Timer` (delay/period in minutes, feed overrides global) and polls `ConfigProvider.timestamp`
  every 5s, restarting itself when the config file changes. The app's NOOP mode is `OnceFeedOperator` with a no-op handler factory.
- **FeedProcessor**: reads the feed, drops items already in the registry, applies the composite filter, then runs the
  composite handler per item and adds it to the registry only if the handler succeeded. Errors are reported as
  `SystemEvent`s, not thrown — one item's failure doesn't stop the rest.
- **Item processors** (filters and handlers) are instantiated reflectively by `DefaultItemProcessorFactory` from the
  config `type` (FQCN, no-arg constructor) and configured by setting Kotlin mutable properties from the config
  `properties` map. Only limited coercion is supported (String→Int, String→Boolean, nested map→`Map<String,String>`),
  because XML config yields strings where JSON/YAML yield typed values. New processors must expose settable `var`s.
- **Config**: `OperatorConfig`/`FeedConfig`/`ItemProcessorConfig` are Jackson 3 (`tools.jackson`) data classes
  shared across JSON/XML/YAML; the XML shape is driven by `@JacksonXmlProperty` annotations (attributes vs repeated
  `<handler>`/`<filter>`/`<feed>` elements). `FileConfigProvider` picks the adapter by file extension, defaulting to XML.
- **Sources**: `XMLFeedSource` fetches via `URLClient` (manual redirect handling via `LocationResolver`, global
  `URLClientDefaults` for user agent/timeout), passes the stream through `XMLFilterReader` (strips the BOM, leading
  whitespace, and characters invalid in XML), and picks `RssXMLFeedParser` or `AtomXMLFeedParser` from the root element. The parsers are StAX
  (Woodstox) event-based and skip namespaced/unknown nested elements.
- **Registry**: `FileItemRegistry` appends one identity per line (GUID, else link, else title) to a file named from
  `registryKey` or derived from the feed URL.
- **Events**: everything reports through `Consumer<FeedEvent>` (`SystemEvent` for lifecycle, `ItemProcessorEvent` for
  processor messages). Processors log via the `print`/`println`/`format`/`formatln` extensions on
  `Consumer<ItemProcessorEvent>` rather than writing to stdout.

## Documentation

`app/README.md` is the user guide for the CLI and config format (including every built-in handler/filter and its
properties); `core/README.md` documents library usage. Keep them in sync when changing config fields, CLI options,
or processor properties.
