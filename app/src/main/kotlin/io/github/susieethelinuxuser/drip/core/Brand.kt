package io.github.susieethelinuxuser.drip.core

/** A service the app knows by name, with its own colour, logo and place to cancel. */
data class Brand(
    /** Stable id kept in the database. Never rename one. */
    val id: String,
    val name: String,
    /** Block colour as 0xAARRGGBB. */
    val color: Long,
    /** Text and logo colour that is readable on [color], as 0xAARRGGBB. */
    val onColor: Long,
    /** Words a bank statement may use for it: upper case, no accents, matched as whole words. */
    val aliases: List<String>,
    /** A guide can have instructions without a website. Null uses general advice. */
    val cancelPage: CancelPage? = null,
    /** SVG path data on a 24 by 24 grid. Null means the app shows the first letter instead. */
    val icon: String? = null,
)
