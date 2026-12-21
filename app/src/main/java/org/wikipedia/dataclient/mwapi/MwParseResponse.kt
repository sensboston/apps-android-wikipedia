package org.wikipedia.dataclient.mwapi

import kotlinx.serialization.Serializable

@Serializable
class MwParseResponse : MwResponse() {

    private val parse: Parse? = null
    val text: String
        get() = parse?.text.orEmpty()
    val sections: List<Section>
        get() = parse?.sections.orEmpty()

    @Serializable
    private class Parse {
        val text: String? = null
        val sections: List<Section>? = null
    }

    // One entry of the table of contents, as returned by action=parse&prop=sections.
    @Serializable
    class Section(
        val toclevel: Int = 0,
        // The heading as HTML; it can hold markup such as <i>.
        val line: String = "",
        val anchor: String = ""
    )
}
