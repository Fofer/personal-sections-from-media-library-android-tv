package com.fofer.personalsections

object RowNames {
    /**
     * A row's title on home. With more than one section shown, the section's name comes
     * first ("Family Library · Movies for Mom") so the rows can be told apart.
     */
    fun name(section: String, row: String, multi: Boolean): String = when {
        !multi -> row.ifBlank { section }
        row.isBlank() -> section
        else -> "$section · $row"
    }
}
