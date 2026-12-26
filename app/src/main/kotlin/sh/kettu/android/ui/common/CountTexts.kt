package sh.kettu.android.ui.common

import sh.kettu.android.app.KettuStrings

/** "1 turn", "2 turns". */
internal fun turnsText(count: Int): String =
    KettuStrings.tf("%lld turns", count)

/** "1 file", "2 files". */
internal fun filesText(count: Int): String =
    KettuStrings.tf("%lld files", count)
