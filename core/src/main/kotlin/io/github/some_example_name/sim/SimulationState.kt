package io.github.some_example_name.sim

/**
 * État de la simulation. Utilisé comme machine à états dans [screen.SimulationScreen].
 *
 * - [Running]      → le monde Box2D avance librement à chaque frame.
 * - [Paused]       → la physique est gelée ; la caméra et l'UI restent actives.
 * - [SteppingOnce] → état transitoire : un seul pas fixe est exécuté puis on revient à [Paused].
 */
sealed class SimulationState {
    object Running      : SimulationState()
    object Paused       : SimulationState()
    object SteppingOnce : SimulationState()
}
