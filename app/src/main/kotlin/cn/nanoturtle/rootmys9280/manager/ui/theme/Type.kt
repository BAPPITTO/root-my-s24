package cn.nanoturtle.rootmys9280.manager.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Typography

val OneUiTypography =
    Typography(
        headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 42.sp),
        headlineMedium = TextStyle(fontSize = 30.sp, lineHeight = 38.sp),
        headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 32.sp),
        titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp),
        titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp),
        titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
        labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
        labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
        labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp),
    )

/**
 * The platform type scale, with one deliberate deviation: identifiers are monospaced.
 *
 * Commit SHAs, version codes, package names and log lines are things a user compares character by
 * character. Proportional digits make that harder, so [VectorMono] is used for them rather than
 * bending the body styles.
 */
val VectorMono: TextStyle =
    TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        letterSpacing = 0.sp,
        // Technical text stays left-to-right even when the app is not. Version numbers, package
        // names and uid/pid triples are identifiers, not prose: dropped into an Arabic paragraph
        // the bidi algorithm reorders their segments, and "2.0 (3049) · API 101" comes out as
        // "API 101 · (3049) 2.0". The string is the same; what it says is not.
        textDirection = TextDirection.Ltr,
    )

/** Log bodies: monospace, tighter line height than the body scale, and small. */
val VectorLogLine: TextStyle =
    TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.sp,
        // A log line is machine output; it is read in the order it was written, always.
        textDirection = TextDirection.Ltr,
    )
