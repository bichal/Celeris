import net.bichal.gradle.gameRuns

plugins {
    id("bichal.neoforge-mod-example")
}

neoForge {
    gameRuns(project, "run-example")
}
