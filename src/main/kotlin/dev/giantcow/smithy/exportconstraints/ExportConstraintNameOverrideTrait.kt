package dev.giantcow.smithy.exportconstraints

import software.amazon.smithy.model.SourceLocation
import software.amazon.smithy.model.node.Node
import software.amazon.smithy.model.shapes.ShapeId
import software.amazon.smithy.model.traits.AbstractTrait
import software.amazon.smithy.model.traits.StringTrait

/**
 * Typed accessor for the `@exportConstraitName` trait declared in
 * `META-INF/smithy/traits.smithy`. Carries a single string value used as
 * the TOML table name for the annotated shape.
 *
 * Registered with smithy via
 * `META-INF/services/software.amazon.smithy.model.traits.TraitService`
 * so `Shape.getTrait(ExportConstraintNameOverrideTrait::class.java)`
 * returns a typed instance.
 */
class ExportConstraintNameOverrideTrait(
    value: String,
    sourceLocation: SourceLocation,
) : StringTrait(ID, value, sourceLocation) {

    constructor(value: String) : this(value, SourceLocation.NONE)

    class Provider : AbstractTrait.Provider(ID) {
        override fun createTrait(target: ShapeId, value: Node): ExportConstraintNameOverrideTrait =
            ExportConstraintNameOverrideTrait(value.expectStringNode().value, value.sourceLocation)
                .also { it.setNodeCache(value) }
    }

    companion object {
        val ID: ShapeId =
            ShapeId.from("dev.giantcow.smithy.exportconstraints#exportConstraitName")
    }
}
