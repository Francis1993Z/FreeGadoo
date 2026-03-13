package io.github.some_example_name

import ktx.app.KtxGame
import ktx.app.KtxScreen
import ktx.async.KtxAsync
import io.github.some_example_name.screen.SimulationScreen

class Main : KtxGame<KtxScreen>() {
    override fun create() {
        KtxAsync.initiate()
        addScreen(SimulationScreen())
        setScreen<SimulationScreen>()
    }
}
