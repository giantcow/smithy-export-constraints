$version: "2"

namespace dev.giantcow.smithy.exportconstraints

/// Overrides the TOML table name a shape gets when emitted by the
/// export-constraints smithy build plugin. Use this to disambiguate
/// shapes that share a simple name across namespaces.
///
/// Example:
///
///   namespace example.users
///   @exportConstraitName("UserName")
///   @length(min: 1, max: 64)
///   string Name
///
///   namespace example.channels
///   @length(min: 3, max: 64)
///   string Name   // emits as `Name` (default)
///
/// Without this trait, two `Name` shapes across namespaces would collide
/// and fail the build.
@trait(selector: ":is(simpleType)")
string exportConstraitName
