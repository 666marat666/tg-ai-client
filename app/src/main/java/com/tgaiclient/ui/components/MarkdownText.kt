package com.tgaiclient.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tgaiclient.ui.theme.AccentBlue
import com.tgaiclient.ui.theme.SurfaceVariantDark
import com.tgaiclient.ui.theme.TextSecondary

@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier
) {
    val lines = remember(markdown) { markdown.lines() }
    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            lines.forEach { rawLine ->
                val line = rawLine.trimEnd()
                when {
                    line.isBlank() -> {
                        Text(text = "", fontSize = 6.sp)
                    }

                    line.startsWith("### ") -> {
                        Text(
                            text = parseInlineMarkdown(line.removePrefix("### ")),
                            style = MaterialTheme.typography.titleMedium,
                            color = AccentBlue,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }

                    line.startsWith("## ") -> {
                        Text(
                            text = parseInlineMarkdown(line.removePrefix("## ")),
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                            color = AccentBlue,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }

                    line.startsWith("# ") -> {
                        Text(
                            text = parseInlineMarkdown(line.removePrefix("# ")),
                            style = MaterialTheme.typography.titleLarge,
                            color = AccentBlue,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }

                    line.startsWith("> ") -> {
                        Text(
                            text = parseInlineMarkdown(line.removePrefix("> ")),
                            style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                            color = TextSecondary,
                            modifier = Modifier.padding(start = 12.dp, top = 2.dp, bottom = 2.dp)
                        )
                    }

                    line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                        val content = line.trimStart().drop(2)
                        Row(modifier = Modifier.padding(start = 6.dp)) {
                            Text(
                                text = "• ",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AccentBlue
                            )
                            Text(
                                text = parseInlineMarkdown(content),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    else -> {
                        Text(
                            text = parseInlineMarkdown(line),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}

private fun parseInlineMarkdown(text: String): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        append(text.substring(i + 2, end))
                        pop()
                        i = end + 2
                    } else {
                        append(text[i])
                        i++
                    }
                }

                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        pushStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = SurfaceVariantDark
                            )
                        )
                        append(" ${text.substring(i + 1, end)} ")
                        pop()
                        i = end + 1
                    } else {
                        append(text[i])
                        i++
                    }
                }

                text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ') -> {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1) {
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        append(text.substring(i + 1, end))
                        pop()
                        i = end + 1
                    } else {
                        append(text[i])
                        i++
                    }
                }

                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }
}
