package nz.eloque.quits.data.transfer

import nz.eloque.quits.application.transfer.DraftMember
import nz.eloque.quits.application.transfer.ImportIssue
import nz.eloque.quits.application.transfer.ImportOrigin
import nz.eloque.quits.application.transfer.MemberRef
import nz.eloque.quits.application.transfer.SkipReason
import nz.eloque.quits.domain.Decimal

/** Minor-unit digits assumed when a file names no currency. */
internal const val DEFAULT_DIGITS = 2

/** Runs [block] for one source row and records an [IllegalArgumentException] from it as that row being skipped. */
internal inline fun <T> MutableList<ImportIssue>.skipOnError(
    at: ImportOrigin,
    block: () -> T,
): T? =
    try {
        block()
    } catch (e: IllegalArgumentException) {
        this += ImportIssue.Skipped(at, SkipReason.Invalid(e.message.orEmpty()))
        null
    }

internal fun requireAmount(
    text: String,
    what: String = "amount",
): Decimal = parseAmount(text) ?: throw IllegalArgumentException("bad $what \"$text\"")

/** A member the file knows only by [name]. */
internal fun namedMember(name: String) = DraftMember(MemberRef(name), name)
