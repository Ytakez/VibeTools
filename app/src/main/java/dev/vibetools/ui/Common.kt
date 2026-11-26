@file:OptIn(ExperimentalMaterial3Api::class)

package dev.vibetools.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.vibetools.core.Highlight
import dev.vibetools.core.Lang
import dev.vibetools.core.Tok

val Mono = FontFamily.Monospace

@Immutable
class HlColors(val keyword: Color, val string: Color, val number: Color, val comment: Color)

@Composable
fun hlColors() = HlColors(
    keyword = MaterialTheme.colorScheme.primary,
    string = Color(0xFF3FA055),
    number = Color(0xFFD98324),
    comment = MaterialTheme.colorScheme.outline,
)

/** Текст с подсветкой синтаксиса. Для очень больших файлов подсветка отключается. */
fun highlighted(text: String, lang: Lang, c: HlColors): AnnotatedString {
    if (text.length > 60_000) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        Highlight.spans(lang, text).forEach {
            val st = when (it.kind) {
                Tok.KEYWORD -> SpanStyle(color = c.keyword)
                Tok.STRING -> SpanStyle(color = c.string)
                Tok.NUMBER -> SpanStyle(color = c.number)
                Tok.COMMENT -> SpanStyle(color = c.comment, fontStyle = FontStyle.Italic)
                Tok.TAG -> SpanStyle(color = c.keyword)
            }
            addStyle(st, it.start.coerceIn(0, text.length), it.end.coerceIn(0, text.length))
        }
    }
}

class HighlightTransformation(private val lang: Lang, private val colors: HlColors) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(highlighted(text.text, lang, colors), OffsetMapping.Identity)
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
    }
}
