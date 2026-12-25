package me.drew.flai.cli.adapter

import me.drew.flai.domain.port.Tool
import me.drew.flai.infrastructure.tool.WorkspaceFileReadTool
import java.io.File

class CliFileReadTool(workdir: File) : Tool by WorkspaceFileReadTool(workdir)
