package dev.giantcow.smithy.exportconstraints

import software.amazon.smithy.build.PluginContext
import software.amazon.smithy.build.SmithyBuildPlugin
import software.amazon.smithy.model.shapes.ShapeId
import software.amazon.smithy.model.shapes.ShapeType
import software.amazon.smithy.model.traits.LengthTrait
import software.amazon.smithy.model.traits.PatternTrait
import software.amazon.smithy.model.traits.RangeTrait

/**
 * Walks shapes that carry one of `@length`, `@range`, `@pattern`
 * (optionally filtered by a namespace prefix) and emits their constraint
 * values as a single TOML file. The TOML is intended to be loaded at
 * runtime by downstream consumers (Rust server, TS website, etc.) so that
 * smithy stays the single source of truth for cross-cutting limits.
 *
 * Settings:
 *   namespacePrefix  string  default ""                  namespace prefix to filter shapes by; ""
 *                                                        means all namespaces, "dev.giantcow." matches
 *                                                        that namespace and all descendants
 *   outputFile       string  default "constraints.toml"  filename written under the plugin output dir
 *
 * Disambiguation:
 *   By default the TOML table key is the shape's simple name. When two
 *   shapes share a simple name (e.g. `users#Name` and `channels#Name`),
 *   apply `@dev.giantcow.smithy.exportconstraints#exportConstraitName("…")`
 *   to one of them to assign a different TOML key.
 */
class ExportConstraintsPlugin : SmithyBuildPlugin {
    override fun getName(): String = "export-constraints"

    override fun execute(context: PluginContext) {
        val settings = context.settings
        val namespacePrefix = settings.getStringMemberOrDefault("namespacePrefix", "")
        val outputFile = settings.getStringMemberOrDefault("outputFile", "constraints.toml")

        println("[export-constraints] Generating constraints file for \"$namespacePrefix*\"")
        val extracted = extract(context.model, namespacePrefix)
        val toml = renderToml(extracted, namespacePrefix)

        context.fileManifest.writeFile(outputFile, toml)

        println("[export-constraints] Shapes generated in ${context.fileManifest.getBaseDir()}/$outputFile\n")
    }

    /** A shape's extracted constraints plus the source ID we'll cite in comments. */
    internal data class Extracted(
        val sourceId: ShapeId,
        val constraints: Constraints,
        val keyOverridden: Boolean,
    )

    internal data class Constraints(
        val lengthMin: Long? = null,
        val lengthMax: Long? = null,
        val rangeMin: Long? = null,
        val rangeMax: Long? = null,
        val pattern: String? = null,
        val sources: List<String> = emptyList(),
    ) {
        fun isEmpty(): Boolean =
            lengthMin == null &&
                lengthMax == null &&
                rangeMin == null &&
                rangeMax == null &&
                pattern == null
    }

    /**
     * Collects shapes keyed by their resolved TOML key. Key resolution:
     *   1. If the shape carries `@exportConstraitName`, use its value.
     *   2. Otherwise, use the shape's simple name.
     * Collisions on the resolved key abort the build with both shape IDs
     * named and instructions to apply the override trait.
     *
     * Result is sorted by key so emitted TOML is stable across builds.
     */
    internal fun extract(
        model: software.amazon.smithy.model.Model,
        namespacePrefix: String,
    ): Map<String, Extracted> {
        val collected = sortedMapOf<String, Extracted>()

        for (shape in model.toSet()) {
            val id = shape.id

            // Skip shapes from prelude / framework namespaces unless the
            // caller explicitly opts into them via an empty prefix.
            if (namespacePrefix.isNotEmpty() && !id.namespace.startsWith(namespacePrefix)) {
                continue
            }
            if (namespacePrefix.isEmpty() && isPreludeNamespace(id.namespace)) {
                continue
            }

            // We only emit constraints for top-level "leaf" types. Members
            // and aggregate types (structures, lists, maps, services,
            // operations) carry traits but their values aren't useful as
            // standalone constants.
            if (!shape.type.isApplicableToConstraints()) {
                continue
            }

            val sources = mutableListOf<String>()
            var lengthMin: Long? = null
            var lengthMax: Long? = null
            var rangeMin: Long? = null
            var rangeMax: Long? = null
            var pattern: String? = null

            shape.getTrait(LengthTrait::class.java).ifPresent { t ->
                lengthMin = t.min.orElse(null)
                lengthMax = t.max.orElse(null)
                sources.add("@length")
            }
            shape.getTrait(RangeTrait::class.java).ifPresent { t ->
                rangeMin = t.min.orElse(null)?.toLong()
                rangeMax = t.max.orElse(null)?.toLong()
                sources.add("@range")
            }
            shape.getTrait(PatternTrait::class.java).ifPresent { t ->
                pattern = t.value
                sources.add("@pattern")
            }

            val c = Constraints(lengthMin, lengthMax, rangeMin, rangeMax, pattern, sources)
            if (c.isEmpty()) continue

            val override = shape.getTrait(ExportConstraintNameOverrideTrait::class.java).orElse(null)
            val key = override?.value ?: id.name
            val keyOverridden = override != null

            val existing = collected[key]
            if (existing != null) {
                throw IllegalStateException(buildCollisionMessage(key, existing, id, keyOverridden))
            }
            collected[key] = Extracted(id, c, keyOverridden)
        }

        // Preserve sort order in a LinkedHashMap.
        val out = LinkedHashMap<String, Extracted>(collected.size)
        for ((k, v) in collected) {
            out[k] = v
        }
        return out
    }

    private fun buildCollisionMessage(
        key: String,
        existing: Extracted,
        incoming: ShapeId,
        incomingOverridden: Boolean,
    ): String {
        val existingDesc =
            if (existing.keyOverridden) "${existing.sourceId} (overridden to `$key`)" else existing.sourceId.toString()
        val incomingDesc = if (incomingOverridden) "$incoming (overridden to `$key`)" else incoming.toString()
        return buildString {
            append("export-constraints: TOML key `")
            append(key)
            append("` is claimed by two shapes: ")
            append(existingDesc)
            append(" and ")
            append(incomingDesc)
            append(". Disambiguate by applying ")
            append("@dev.giantcow.smithy.exportconstraints#exportConstraitName(\"…\") ")
            append("to one of the shapes with a unique key value.")
        }
    }

    private fun isPreludeNamespace(ns: String): Boolean =
        ns == "smithy.api" ||
            ns == "smithy.framework" ||
            ns.startsWith("aws.") ||
            ns.startsWith("smithy.")

    private fun ShapeType.isApplicableToConstraints(): Boolean =
        when (this) {
            ShapeType.STRING,
            ShapeType.BYTE,
            ShapeType.SHORT,
            ShapeType.INTEGER,
            ShapeType.LONG,
            ShapeType.FLOAT,
            ShapeType.DOUBLE,
            ShapeType.BIG_INTEGER,
            ShapeType.BIG_DECIMAL,
            ShapeType.BLOB,
            ShapeType.TIMESTAMP,
            -> true

            else -> false
        }

    internal fun renderToml(
        extracted: Map<String, Extracted>,
        namespacePrefix: String,
    ): String =
        buildString {
            append(
                "# DO NOT EDIT — This file is generated by the export-constraints smithy plugin\n",
            )
            append(
                "# \thttps://github.com/giantcow/smithy-export-constraints\n",
            )
            append("# Sourced from constraint traits in your smithy model")
            if (namespacePrefix.isNotEmpty()) {
                append(" (namespace prefix `").append(namespacePrefix).append("`)")
            }
            append(".\n")
            append("# Re-run `smithy build` to refresh.\n")
            append("# Each table is one constrained shape; per-table comments name the\n")
            append("# fully-qualified shape and the constraint traits sourced from it.\n\n")

            for ((key, e) in extracted) {
                append("# from ")
                    .append(e.sourceId)
                    .append(" (")
                    .append(e.constraints.sources.joinToString(", "))
                if (e.keyOverridden) {
                    append(", @exportConstraitName")
                }
                append(")\n")
                append('[').append(key).append("]\n")
                e.constraints.lengthMin?.let { append("length_min = ").append(it).append('\n') }
                e.constraints.lengthMax?.let { append("length_max = ").append(it).append('\n') }
                e.constraints.rangeMin?.let { append("range_min = ").append(it).append('\n') }
                e.constraints.rangeMax?.let { append("range_max = ").append(it).append('\n') }
                e.constraints.pattern?.let { append("pattern = \"").append(tomlEscape(it)).append("\"\n") }
                append('\n')
            }
        }

    private fun tomlEscape(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
