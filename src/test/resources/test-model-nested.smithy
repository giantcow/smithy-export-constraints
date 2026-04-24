$version: "2"

namespace example.v1.nested

@length(min: 1, max: 64)
string Tag

@length(min: 1, max: 10)
string LengthConstraintInMultipleNamespaces
