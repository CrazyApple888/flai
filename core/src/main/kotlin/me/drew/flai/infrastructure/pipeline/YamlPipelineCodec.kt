package me.drew.flai.infrastructure.pipeline

import me.drew.flai.domain.model.Pipeline
import me.drew.flai.domain.port.PipelineCodec

class YamlPipelineCodec(
    private val parserFactory: () -> YamlPipelineParser,
    private val serializer: YamlPipelineSerializer,
) : PipelineCodec {
    override fun parse(content: String): Pipeline = parserFactory().parse(content)
    override fun serialize(pipeline: Pipeline): String = serializer.serialize(pipeline)
}
