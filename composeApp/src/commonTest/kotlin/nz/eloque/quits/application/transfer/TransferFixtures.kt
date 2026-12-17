package nz.eloque.quits.application.transfer

import nz.eloque.quits.domain.Group
import nz.eloque.quits.domain.MemberId

internal fun Group.member(name: String): MemberId = members.single { it.name == name }.id

/** Ids that sort in the opposite order of their creation, so tests catch code that relies on creation order. */
internal fun descendingIds(prefix: String): () -> String {
    var next = 999
    return { "$prefix-${next--}" }
}
