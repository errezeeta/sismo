package dev.javi.sismo.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int

/** Una fase viaja como ["DEEP", 0, 60]: son decenas por noche. */
object SegmentSerializer : KSerializer<Segment> {
    private val list = ListSerializer(JsonPrimitive.serializer())
    override val descriptor: SerialDescriptor = list.descriptor
    override fun serialize(encoder: Encoder, value: Segment) =
        list.serialize(encoder, listOf(JsonPrimitive(value.stage), JsonPrimitive(value.from), JsonPrimitive(value.to)))
    override fun deserialize(decoder: Decoder): Segment = list.deserialize(decoder).let { Segment(it[0].content, it[1].int, it[2].int) }
}
