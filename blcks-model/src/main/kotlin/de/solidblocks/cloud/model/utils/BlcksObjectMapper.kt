package de.solidblocks.cloud.model.utils

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.datatype.jsr310.ser.InstantSerializer
import com.fasterxml.jackson.module.kotlin.jsonMapper
import com.fasterxml.jackson.module.kotlin.kotlinModule

fun blcksObjectMapper(): ObjectMapper =
    jsonMapper {
        val javaTimeModule = JavaTimeModule()
        javaTimeModule.addSerializer(InstantSerializer.INSTANCE)
        addModule(javaTimeModule)
        addModule(kotlinModule())
    }
