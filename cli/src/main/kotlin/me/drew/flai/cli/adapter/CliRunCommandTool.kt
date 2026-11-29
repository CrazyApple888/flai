package me.drew.flai.cli.adapter

import me.drew.flai.domain.port.Tool
import me.drew.flai.infrastructure.tool.WorkspaceRunCommandTool
import java.io.File

class CliRunCommandTool(workdir: File) : Tool by WorkspaceRunCommandTool(workdir)
