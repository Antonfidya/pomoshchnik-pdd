package ru.p10.pdd.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class BlockKind {
    /** Plain explanation. */
    @SerialName("text") TEXT,
    /** Bulleted [TextbookBlock.items]. */
    @SerialName("list") LIST,
    /** The rule in plain words with the points it rests on. */
    @SerialName("rule") RULE,
    /** A story from everyday driving. */
    @SerialName("life") LIFE,
    /** A common mistake and how to avoid it. */
    @SerialName("mistake") MISTAKE,
    /** Advice that is not a requirement of the law. */
    @SerialName("advice") ADVICE,
    /** Pictures of road signs by number. */
    @SerialName("signs") SIGNS,
    /** A drawing or an animation from the lesson scenes. */
    @SerialName("scene") SCENE,
}

@Serializable
data class TextbookBlock(
    val kind: BlockKind,
    val title: String = "",
    val text: String = "",
    val items: List<String> = emptyList(),
    val points: List<String> = emptyList(),
    val signs: List<String> = emptyList(),
    val scene: String = "",
)

@Serializable
data class TextbookSection(val title: String, val blocks: List<TextbookBlock>)

/** A training question written for the book. It is not from the official set. */
@Serializable
data class TextbookCheck(val question: String, val options: List<String>, val answer: Int, val why: String, val points: List<String> = emptyList())

@Serializable
data class TextbookTopic(
    val id: String,
    val order: Int,
    val title: String,
    val summary: String,
    val minutes: Int,
    val sections: List<TextbookSection>,
    val checks: List<TextbookCheck>,
)
