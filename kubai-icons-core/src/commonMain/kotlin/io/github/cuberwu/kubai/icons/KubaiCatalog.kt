package io.github.cuberwu.kubai.icons

/**
 * Opt-in marker for full icon catalog APIs (`KubaiLayeredCatalog`, `KubaiDuotoneCatalog`,
 * `KubaiLineCatalog`).
 *
 * Referencing a full catalog keeps every icon in that style reachable, preventing R8 and
 * Kotlin/Native dead-code elimination from stripping unused icons. Use this API only for
 * icon browsers, pickers, or demos; import individual icon properties directly for regular UI.
 */
@RequiresOptIn(
    message = "Full icon catalogs reference every icon in the style and prevent R8 / Kotlin/Native " +
        "tree-shaking of unused icons. Use only for icon browsers or pickers; import individual " +
        "icon properties directly for normal app UI.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
annotation class KubaiFullCatalogApi

/**
 * Metadata descriptor for a single icon entry in a [KubaiIconCatalog].
 *
 * @property name Upstream kebab-case icon name (e.g. `"folder-plus"`).
 * @property propertyName Kotlin top-level property name (e.g. `"FolderPlus"`).
 * @property baseName Parent base icon kebab-case name when this entry is a badged or slash
 *   variant (e.g. `"folder"` for `"folder-plus"`), or `null` for standalone base icons.
 */
data class KubaiCatalogEntry(
    val name: String,
    val propertyName: String,
    val baseName: String? = null,
)

/**
 * Tree-shakeable, lazy full catalog for a single Kubai icon style.
 *
 * When unreferenced by application code, the catalog object and all unreferenced icons are
 * stripped by R8 and Kotlin/Native dead-code elimination.
 */
@KubaiFullCatalogApi
interface KubaiIconCatalog {
    /** Icon style covered by this catalog. */
    val style: KubaiIconStyle

    /** Sorted list of all icon descriptors in this style. */
    val entries: List<KubaiCatalogEntry>

    /** Total number of icons in this style. */
    val size: Int
        get() = entries.size

    /** Lazily resolves the [KubaiIconData] at [index] in [entries]. */
    operator fun get(index: Int): KubaiIconData

    /** Looks up a [KubaiIconData] by upstream kebab-case [name], or returns `null` if absent. */
    fun findByName(name: String): KubaiIconData?
}
