package com.tgaiclient.tdlib

import org.drinkless.tdlib.TdApi

data class ExtractedMessageContent(
    val text: String,
    val mediaType: String?,
    val tdFile: TdApi.File?,
    val fileExtension: String
)

object MessageMapper {
    fun extractContent(content: TdApi.MessageContent?): ExtractedMessageContent {
        return when (content) {
            is TdApi.MessageText -> ExtractedMessageContent(
                text = content.text?.text.orEmpty(),
                mediaType = null,
                tdFile = null,
                fileExtension = ""
            )

            is TdApi.MessagePhoto -> {
                val largestPhoto = content.photo?.sizes
                    ?.maxByOrNull { it.width.toLong() * it.height.toLong() }
                    ?.photo
                ExtractedMessageContent(
                    text = content.caption?.text.orEmpty(),
                    mediaType = "photo",
                    tdFile = largestPhoto,
                    fileExtension = "jpg"
                )
            }

            is TdApi.MessageVoiceNote -> ExtractedMessageContent(
                text = content.caption?.text.orEmpty(),
                mediaType = "voice",
                tdFile = content.voiceNote?.voice,
                fileExtension = "ogg"
            )

            is TdApi.MessageVideo -> {
                val ext = extractExtension(content.video?.fileName, "mp4")
                ExtractedMessageContent(
                    text = content.caption?.text.orEmpty(),
                    mediaType = "video",
                    tdFile = content.video?.video,
                    fileExtension = ext
                )
            }

            is TdApi.MessageVideoNote -> ExtractedMessageContent(
                text = "",
                mediaType = "video_note",
                tdFile = content.videoNote?.video,
                fileExtension = "mp4"
            )

            is TdApi.MessageDocument -> {
                val fileName = content.document?.fileName.orEmpty()
                val caption = content.caption?.text.orEmpty()
                val combinedText = when {
                    caption.isNotBlank() && fileName.isNotBlank() -> "$caption ($fileName)"
                    caption.isNotBlank() -> caption
                    else -> fileName
                }
                ExtractedMessageContent(
                    text = combinedText,
                    mediaType = "document",
                    tdFile = content.document?.document,
                    fileExtension = extractExtension(fileName, "bin")
                )
            }

            is TdApi.MessageAudio -> {
                val meta = listOfNotNull(
                    content.audio?.performer?.takeIf { it.isNotBlank() },
                    content.audio?.title?.takeIf { it.isNotBlank() }
                ).joinToString(" — ")
                val caption = content.caption?.text.orEmpty()
                val combinedText = listOf(caption, meta).filter { it.isNotBlank() }.joinToString("\n")
                ExtractedMessageContent(
                    text = combinedText,
                    mediaType = "audio",
                    tdFile = content.audio?.audio,
                    fileExtension = extractExtension(content.audio?.fileName, "mp3")
                )
            }

            is TdApi.MessageAnimation -> ExtractedMessageContent(
                text = content.caption?.text.orEmpty(),
                mediaType = "animation",
                tdFile = content.animation?.animation,
                fileExtension = "mp4"
            )

            is TdApi.MessageSticker -> ExtractedMessageContent(
                text = content.sticker?.emoji.orEmpty(),
                mediaType = "sticker",
                tdFile = null,
                fileExtension = ""
            )

            null -> ExtractedMessageContent(
                text = "",
                mediaType = null,
                tdFile = null,
                fileExtension = ""
            )

            else -> {
                val fallbackType = content.javaClass.simpleName
                    .removePrefix("Message")
                    .lowercase()
                ExtractedMessageContent(
                    text = "",
                    mediaType = fallbackType,
                    tdFile = null,
                    fileExtension = ""
                )
            }
        }
    }

    fun extractReplyToMessageId(message: TdApi.Message): Long? {
        val reply = message.replyTo as? TdApi.MessageReplyToMessage ?: return null
        return reply.messageId.takeIf { it != 0L }
    }

    private fun extractExtension(fileName: String?, defaultExt: String): String {
        val clean = fileName?.substringAfterLast('.', "")
            ?.lowercase()
            ?.replace(Regex("[^a-z0-9]"), "")
            .orEmpty()
        return if (clean.length in 1..8) clean else defaultExt
    }
}
