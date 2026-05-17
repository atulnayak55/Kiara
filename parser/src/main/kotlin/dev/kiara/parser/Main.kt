package dev.kiara.parser

import java.io.File

fun main(args: Array<String>) {
    val systemView = args.contains("--system")
    val positional = args.filterNot { it == "--system" }
    val input = positional.getOrNull(0)?.let(::File)
        ?: error("Usage: gradle :parser:run --args '<input.xml> [output.json] [--system]'")
    val output = positional.getOrNull(1)?.let(::File)

    val screen = AccessibilityTreeParser().parseXml(input)
    val json = if (systemView) screen.toSystemJson() else screen.toJson()

    if (output != null) {
        output.parentFile?.mkdirs()
        output.writeText(json)
        val viewName = if (systemView) "system" else "llm"
        println("Wrote ${screen.nodes.size} $viewName nodes to ${output.path}")
    } else {
        println(json)
    }
}
