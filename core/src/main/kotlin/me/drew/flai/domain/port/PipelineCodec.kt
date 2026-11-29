package me.drew.flai.domain.port

import me.drew.flai.domain.model.Pipeline

interface PipelineCodec {
    fun parse(content: String): Pipeline
    fun serialize(pipeline: Pipeline): String
}
