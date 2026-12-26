package org.jetbrains.compose.resources

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource as androidVectorResource
import androidx.compose.ui.text.font.Font as AndroidFont
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

typealias DrawableResource = Int
typealias StringResource = Int

@Composable
fun stringResource(id: Int): String = androidx.compose.ui.res.stringResource(id)

@Composable
fun stringResource(id: Int, vararg formatArgs: Any): String =
    androidx.compose.ui.res.stringResource(id, *formatArgs)

@Composable
fun pluralStringResource(id: Int, quantity: Int, vararg formatArgs: Any): String =
    androidx.compose.ui.res.pluralStringResource(id, quantity, *formatArgs)

@Composable
fun stringArrayResource(id: Int): Array<String> =
    androidx.compose.ui.res.stringArrayResource(id)

@Composable
fun painterResource(id: Int): Painter =
    androidx.compose.ui.res.painterResource(id)

@Composable
fun vectorResource(id: Int): ImageVector =
    ImageVector.androidVectorResource(id)

fun Font(
    res: Int,
    weight: FontWeight = FontWeight.Normal,
    style: FontStyle = FontStyle.Normal,
): androidx.compose.ui.text.font.Font = AndroidFont(res, weight, style)
