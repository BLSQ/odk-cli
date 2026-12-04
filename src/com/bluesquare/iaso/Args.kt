package com.bluesquare.iaso

import com.beust.jcommander.Parameter

data class Args(
    @Parameter(names = ["-y", "--yaml"], description = "The YAML to test", arity = 1, order = 0)
    var yaml: String = "",
    @Parameter(names = ["-f", "--yaml-file"], description = "The YAML file to test", arity = 1, order = 0)
    var yamlFile: String = "",
)
