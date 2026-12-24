package com.qgming.zlib.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Book
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.icon.symbol.Data
import top.yukonga.miuix.kmp.icon.symbol.Date
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.ExpandList
import top.yukonga.miuix.kmp.icon.symbol.Favorites
import top.yukonga.miuix.kmp.icon.symbol.FavoritesFill
import top.yukonga.miuix.kmp.icon.symbol.FolderFill
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.LikeSelected
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.Messages
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.NoNetwork1
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Replace
import top.yukonga.miuix.kmp.icon.symbol.Reset
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.SearchBoxClear
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.icon.symbol.Show
import top.yukonga.miuix.kmp.icon.symbol.Starred
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.icon.symbol.Translate
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.symbol.toImageVector

/**
 * Centralized static [ImageVector] snapshots materialized lazily from Miuix 0.9.5-rc06
 * variable symbols (`miuix-icons-symbol`), avoiding per-recomposition vector allocation.
 */
internal object ZlibIcons {
    val Add: ImageVector by lazy { MiuixIcons.Symbol.Add.toImageVector() }
    val Book: ImageVector by lazy { MiuixIcons.Symbol.Book.toImageVector() }

    /**
     * Hollow outline book icon matching Miuix 28dp outline navigation icons (`Notes`, `Settings`),
     * since `miuix-icons-symbol` only ships a filled `Book` glyph.
     */
    val BookshelfOutline: ImageVector by lazy {
        ImageVector.Builder(
            name = "BookshelfOutline",
            defaultWidth = 28.dp,
            defaultHeight = 28.dp,
            viewportWidth = 28f,
            viewportHeight = 28f,
        ).apply {
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                // Front cover + left spine wrapping into the bottom page curve.
                moveTo(6.0f, 21.1f)
                verticalLineTo(7.0f)
                quadTo(6.0f, 4.6f, 8.4f, 4.6f)
                horizontalLineTo(20.1f)
                quadTo(22.0f, 4.6f, 22.0f, 6.5f)
                verticalLineTo(19.0f)
                horizontalLineTo(8.4f)
                quadTo(6.0f, 19.0f, 6.0f, 21.1f)
                // Bottom page pocket.
                quadTo(6.0f, 23.4f, 8.4f, 23.4f)
                horizontalLineTo(21.4f)
            }
            // Subtle hollow bookmark ribbon hanging from the top edge.
            path(
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12.8f, 4.6f)
                verticalLineTo(11.3f)
                lineTo(15.3f, 9.6f)
                lineTo(17.8f, 11.3f)
                verticalLineTo(4.6f)
            }
        }.build()
    }
    val ChevronBackward: ImageVector by lazy { MiuixIcons.Symbol.ChevronBackward.toImageVector() }
    val Close: ImageVector by lazy { MiuixIcons.Symbol.Close1.toImageVector() }
    val Contacts: ImageVector by lazy { MiuixIcons.Symbol.Contacts.toImageVector() }
    val Data: ImageVector by lazy { MiuixIcons.Symbol.Data.toImageVector() }
    val Date: ImageVector by lazy { MiuixIcons.Symbol.Date.toImageVector() }
    val Document: ImageVector by lazy { MiuixIcons.Symbol.Document.toImageVector() }
    val Download: ImageVector by lazy { MiuixIcons.Symbol.Download.toImageVector() }
    val ExpandList: ImageVector by lazy { MiuixIcons.Symbol.ExpandList.toImageVector() }
    val FavoriteFill: ImageVector by lazy { MiuixIcons.Symbol.FavoritesFill.toImageVector() }
    val FavoriteOutline: ImageVector by lazy { MiuixIcons.Symbol.Favorites.toImageVector() }
    val FolderFill: ImageVector by lazy { MiuixIcons.Symbol.FolderFill.toImageVector() }
    val Hide: ImageVector by lazy { MiuixIcons.Symbol.Hide.toImageVector() }
    val LikeSelected: ImageVector by lazy { MiuixIcons.Symbol.LikeSelected.toImageVector() }
    val Lock: ImageVector by lazy { MiuixIcons.Symbol.Lock.toImageVector() }
    val Messages: ImageVector by lazy { MiuixIcons.Symbol.Messages.toImageVector() }
    val More: ImageVector by lazy { MiuixIcons.Symbol.More.toImageVector() }
    val NoNetwork: ImageVector by lazy { MiuixIcons.Symbol.NoNetwork1.toImageVector() }
    val Notes: ImageVector by lazy { MiuixIcons.Symbol.Notes.toImageVector() }
    val Ok: ImageVector by lazy { MiuixIcons.Symbol.Ok.toImageVector() }
    val Pause: ImageVector by lazy { MiuixIcons.Symbol.Pause.toImageVector() }
    val Play: ImageVector by lazy { MiuixIcons.Symbol.Play.toImageVector() }
    val Refresh: ImageVector by lazy { MiuixIcons.Symbol.Refresh.toImageVector() }
    val Replace: ImageVector by lazy { MiuixIcons.Symbol.Replace.toImageVector() }
    val Reset: ImageVector by lazy { MiuixIcons.Symbol.Reset.toImageVector() }
    val Search: ImageVector by lazy { MiuixIcons.Symbol.Search.toImageVector() }
    val SearchCleanup: ImageVector by lazy { MiuixIcons.Symbol.SearchBoxClear.toImageVector() }
    val Settings: ImageVector by lazy { MiuixIcons.Symbol.Settings.toImageVector() }
    val Share: ImageVector by lazy { MiuixIcons.Symbol.Share.toImageVector() }
    val Show: ImageVector by lazy { MiuixIcons.Symbol.Show.toImageVector() }
    val StarFill: ImageVector by lazy { MiuixIcons.Symbol.Starred.toImageVector() }
    val Theme: ImageVector by lazy { MiuixIcons.Symbol.Theme.toImageVector() }
    val Translate: ImageVector by lazy { MiuixIcons.Symbol.Translate.toImageVector() }
    val Tune: ImageVector by lazy { MiuixIcons.Symbol.Tune.toImageVector() }
}
