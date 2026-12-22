package io.github.kvth.hiroi

/** The icons of the results' buttons, as the app's ic_volume and ic_edit, in the text's colour (`.icon` in [ResultsHtml]'s styles) */
internal object ResultIcons {
    val AUDIO = icon("M4,9.5H7.5L12,5.5V18.5L7.5,14.5H4ZM15.5,9A4.2,4.2 0,0 1,15.5 15M18,6.5A8,8 0,0 1,18 17.5")
    val EDIT = icon("M16,4L20,8L9,19L4,20L5,15ZM13.5,6.5L17.5,10.5")

    private fun icon(path: String) = "<svg class=\"icon\" viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"$path\"/></svg>"
}
