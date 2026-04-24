$version: "2"

namespace example.v1

use dev.giantcow.smithy.exportconstraints#exportConstraitName

@length(min: 3, max: 1024)
string MyName

@pattern("^[A-Za-z0-9_~\\-]{21}$")
string MyId

@range(min: 1, max: 50)
integer PageSize

@pattern("^[A-Za-z0-9_-]{28}$")
string NextToken

// Disambiguates against the same-named shape in `example.v1.nested`.
@exportConstraitName("AVeryDifferentName")
@length(min: 1, max: 10)
string LengthConstraintInMultipleNamespaces
