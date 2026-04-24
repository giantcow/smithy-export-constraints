package dev.giantcow.smithy.exportconstraints

import software.amazon.smithy.build.MockManifest
import software.amazon.smithy.build.PluginContext
import software.amazon.smithy.model.Model
import software.amazon.smithy.model.node.Node
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests share a single shape: declare a tiny smithy model inline, run the
 * plugin, assert on the resulting TOML (or the thrown exception). All
 * model-loading + plugin-invocation plumbing lives in the helpers below
 * so each test reads as `model → expectation`.
 */
class ExportConstraintsPluginTest {
    // ───────────────────────────── helpers ─────────────────────────────

    /**
     * Assembles a model from one or more inline smithy source strings.
     * `discoverModels()` is required so smithy picks up this plugin's
     * own `@exportConstraitName` trait definition from META-INF/smithy/.
     */
    private fun assemble(vararg sources: String): Model {
        val assembler = Model.assembler().discoverModels()
        sources.forEachIndexed { i, src ->
            assembler.addUnparsedModel("test-$i.smithy", src.trimIndent())
        }
        return assembler.assemble().unwrap()
    }

    private fun runPlugin(
        model: Model,
        settings: Map<String, Any> = emptyMap(),
    ): MockManifest {
        val manifest = MockManifest()
        val node =
            Node
                .objectNodeBuilder()
                .apply {
                    settings.forEach { (k, v) ->
                        when (v) {
                            is String -> withMember(k, v)
                            is Number -> withMember(k, v)
                            else -> error("unsupported setting type: ${v::class}")
                        }
                    }
                }.build()
        ExportConstraintsPlugin().execute(
            PluginContext.builder().model(model).fileManifest(manifest).settings(node).build(),
        )
        return manifest
    }

    /** Assemble + run + return the rendered TOML. */
    private fun toml(
        vararg sources: String,
        settings: Map<String, Any> = emptyMap(),
    ): String {
        val outputFile = settings["outputFile"]?.toString() ?: "constraints.toml"
        return runPlugin(assemble(*sources), settings).getFileString(outputFile).orElseThrow()
    }

    /** Assemble + run, expecting the plugin to throw. */
    private fun expectFail(
        vararg sources: String,
        settings: Map<String, Any> = emptyMap(),
    ): Throwable = assertFails { runPlugin(assemble(*sources), settings) }

    /** A minimal valid model used by tests that don't care about the model itself. */
    private val singleString =
        """
        ${'$'}version: "2"
        namespace t
        @length(min: 3, max: 1024) string Name
        """

    // ───────────────────────────── @length ─────────────────────────────

    @Test
    fun `length emits both min and max`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @length(min: 3, max: 10) string S
                """,
            )
        assertContains(out, "[S]")
        assertContains(out, "length_min = 3")
        assertContains(out, "length_max = 10")
    }

    @Test
    fun `length emits only min when max omitted`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @length(min: 3) string S
                """,
            )
        assertContains(out, "length_min = 3")
        assertFalse(out.contains("length_max"), "max should not be emitted when not set")
    }

    @Test
    fun `length emits only max when min omitted`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @length(max: 10) string S
                """,
            )
        assertContains(out, "length_max = 10")
        assertFalse(out.contains("length_min"), "min should not be emitted when not set")
    }

    @Test
    fun `length applies to blob shapes`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @length(min: 1, max: 1024) blob B
                """,
            )
        assertContains(out, "[B]")
        assertContains(out, "length_min = 1")
        assertContains(out, "length_max = 1024")
    }

    // ───────────────────────────── @range ─────────────────────────────

    @Test
    fun `range emits both min and max`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @range(min: 1, max: 50) integer I
                """,
            )
        assertContains(out, "[I]")
        assertContains(out, "range_min = 1")
        assertContains(out, "range_max = 50")
    }

    @Test
    fun `range applies to byte shapes`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @range(min: 0, max: 100) byte B
                """,
            )
        assertContains(out, "[B]")
        assertContains(out, "range_min = 0")
    }

    @Test
    fun `range applies to long shapes`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @range(min: 0, max: 1000000) long L
                """,
            )
        assertContains(out, "[L]")
        assertContains(out, "range_max = 1000000")
    }

    @Test
    fun `range emits only min when max omitted`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @range(min: 0) integer I
                """,
            )
        assertContains(out, "range_min = 0")
        assertFalse(out.contains("range_max"))
    }

    // ───────────────────────────── @pattern ─────────────────────────────

    @Test
    fun `pattern emits as quoted string`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @pattern("^[a-z]+${'$'}") string S
                """,
            )
        assertContains(out, "pattern = \"^[a-z]+\$\"")
    }

    @Test
    fun `pattern with backslash escaped for TOML`() {
        // Smithy source `\\-` parses to literal `\-`; TOML escapes the backslash
        // back to `\\-` on emit.
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @pattern("^[a-z\\-]+${'$'}") string S
                """,
            )
        assertContains(out, "pattern = \"^[a-z\\\\-]+\$\"")
    }

    // ─────────────────────────── multiple traits ───────────────────────────

    @Test
    fun `length and pattern on the same shape both emitted`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @length(min: 1, max: 10)
                @pattern("^[a-z]+${'$'}") string S
                """,
            )
        assertContains(out, "length_min = 1")
        assertContains(out, "length_max = 10")
        assertContains(out, "pattern = \"^[a-z]+\$\"")
    }

    @Test
    fun `back-reference comment lists every source trait`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @length(min: 1, max: 10)
                @pattern("^[a-z]+${'$'}") string S
                """,
            )
        assertContains(out, "# from t#S (@length, @pattern)")
    }

    // ────────────────────────── shape-type filter ──────────────────────────

    @Test
    fun `aggregate shapes are not extracted`() {
        // @length is valid on lists per smithy, but aggregates are filtered.
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @length(min: 1, max: 10) string Kept
                @length(min: 1, max: 10) list NotKept { member: Kept }
                @length(min: 1, max: 10) map MapNotKept { key: String, value: String }
                """,
            )
        assertContains(out, "[Kept]")
        assertFalse(out.contains("[NotKept]"))
        assertFalse(out.contains("[MapNotKept]"))
    }

    @Test
    fun `member shapes are not extracted even when carrying a constraint trait`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                structure Wrapper {
                    @required @length(min: 1, max: 10) name: String
                }
                """,
            )
        assertFalse(out.contains("[name]"))
        assertFalse(out.contains("Wrapper\$name"))
    }

    @Test
    fun `enum is not extracted`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                enum Color { RED, GREEN, BLUE }
                """,
            )
        assertFalse(out.contains("[Color]"))
    }

    // ─────────────────────────── namespace filter ───────────────────────────

    @Test
    fun `default empty prefix excludes prelude shapes`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                @length(min: 1, max: 10) string S
                """,
            )
        assertContains(out, "[S]")
        assertFalse(out.contains("[String]"), "smithy.api#String should be filtered")
        assertFalse(out.contains("[Document]"))
    }

    @Test
    fun `prefix scopes to matching namespaces`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace included.x
                @length(min: 1, max: 10) string Kept
                """,
                """
                ${'$'}version: "2"
                namespace excluded.y
                @length(min: 1, max: 10) string Dropped
                """,
                settings = mapOf("namespacePrefix" to "included."),
            )
        assertContains(out, "[Kept]")
        assertFalse(out.contains("[Dropped]"))
    }

    @Test
    fun `trailing-dot prefix matches descendants but not the parent name itself`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace top
                @length(min: 1, max: 10) string Parent
                """,
                """
                ${'$'}version: "2"
                namespace top.child
                @length(min: 1, max: 10) string Child
                """,
                settings = mapOf("namespacePrefix" to "top."),
            )
        assertContains(out, "[Child]")
        assertFalse(out.contains("[Parent]"), "namespace `top` does not start with `top.`")
    }

    // ───────────────────────────── output file ─────────────────────────────

    @Test
    fun `default outputFile is constraints toml`() {
        val manifest = runPlugin(assemble(singleString))
        assertTrue(manifest.getFileString("constraints.toml").isPresent)
    }

    @Test
    fun `custom outputFile setting respected`() {
        val manifest = runPlugin(assemble(singleString), mapOf("outputFile" to "custom.toml"))
        assertTrue(manifest.getFileString("custom.toml").isPresent)
        assertFalse(manifest.getFileString("constraints.toml").isPresent)
    }

    // ───────────────────────── header / structure ─────────────────────────

    @Test
    fun `header credits the plugin`() {
        assertContains(toml(singleString), "export-constraints smithy plugin")
    }

    @Test
    fun `header includes namespace prefix when set`() {
        val out = toml(singleString, settings = mapOf("namespacePrefix" to "t."))
        assertContains(out, "namespace prefix `t.`")
    }

    @Test
    fun `header omits namespace prefix when empty`() {
        assertFalse(toml(singleString).contains("namespace prefix"))
    }

    @Test
    fun `back-reference cites the fully qualified shape ID`() {
        assertContains(toml(singleString), "# from t#Name")
    }

    // ───────────────────────────── override trait ─────────────────────────────

    @Test
    fun `override trait changes the TOML key`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                use dev.giantcow.smithy.exportconstraints#exportConstraitName
                @exportConstraitName("Aliased")
                @length(min: 1, max: 10) string Original
                """,
            )
        assertContains(out, "[Aliased]")
        assertFalse(out.contains("[Original]"), "simple name should not appear when overridden")
    }

    @Test
    fun `override trait noted in back-reference source list`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                use dev.giantcow.smithy.exportconstraints#exportConstraitName
                @exportConstraitName("Aliased")
                @length(min: 1, max: 10) string Original
                """,
            )
        assertContains(out, "(@length, @exportConstraitName)")
    }

    @Test
    fun `override on one shape leaves siblings using their simple names`() {
        val out =
            toml(
                """
                ${'$'}version: "2"
                namespace t
                use dev.giantcow.smithy.exportconstraints#exportConstraitName
                @exportConstraitName("Aliased")
                @length(min: 1, max: 10) string Renamed
                @length(min: 1, max: 10) string Untouched
                """,
            )
        assertContains(out, "[Aliased]")
        assertContains(out, "[Untouched]")
    }

    // ────────────────────────────── collisions ──────────────────────────────

    @Test
    fun `simple-name collision across namespaces fails`() {
        val ex =
            expectFail(
                """
                ${'$'}version: "2"
                namespace one
                @length(min: 1, max: 10) string Name
                """,
                """
                ${'$'}version: "2"
                namespace two
                @length(min: 1, max: 10) string Name
                """,
            )
        assertContains(ex.message ?: "", "TOML key `Name`")
    }

    @Test
    fun `collision error names both shape IDs`() {
        val ex =
            expectFail(
                """
                ${'$'}version: "2"
                namespace one
                @length(min: 1, max: 10) string Name
                """,
                """
                ${'$'}version: "2"
                namespace two
                @length(min: 1, max: 10) string Name
                """,
            )
        assertContains(ex.message ?: "", "one#Name")
        assertContains(ex.message ?: "", "two#Name")
    }

    @Test
    fun `collision error points users at the override trait`() {
        val ex =
            expectFail(
                """
                ${'$'}version: "2"
                namespace one
                @length(min: 1, max: 10) string Name
                """,
                """
                ${'$'}version: "2"
                namespace two
                @length(min: 1, max: 10) string Name
                """,
            )
        assertContains(ex.message ?: "", "@dev.giantcow.smithy.exportconstraints#exportConstraitName")
    }

    @Test
    fun `two overrides resolving to the same key still collide`() {
        val ex =
            expectFail(
                """
                ${'$'}version: "2"
                namespace one
                use dev.giantcow.smithy.exportconstraints#exportConstraitName
                @exportConstraitName("Same")
                @length(min: 1, max: 10) string A
                """,
                """
                ${'$'}version: "2"
                namespace two
                use dev.giantcow.smithy.exportconstraints#exportConstraitName
                @exportConstraitName("Same")
                @length(min: 1, max: 10) string B
                """,
            )
        assertContains(ex.message ?: "", "TOML key `Same`")
        assertContains(ex.message ?: "", "(overridden to `Same`)")
    }

    @Test
    fun `override colliding with another shape's simple name fails`() {
        val ex =
            expectFail(
                """
                ${'$'}version: "2"
                namespace one
                use dev.giantcow.smithy.exportconstraints#exportConstraitName
                @exportConstraitName("Other")
                @length(min: 1, max: 10) string A
                """,
                """
                ${'$'}version: "2"
                namespace two
                @length(min: 1, max: 10) string Other
                """,
            )
        assertContains(ex.message ?: "", "TOML key `Other`")
    }

    // ─────────────────────────── plugin metadata ───────────────────────────

    @Test
    fun `plugin name matches the smithy-build-json key`() {
        assertEquals("export-constraints", ExportConstraintsPlugin().name)
    }
}
