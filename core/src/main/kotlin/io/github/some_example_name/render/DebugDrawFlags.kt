package io.github.some_example_name.render

/**
 * Drapeaux de visualisation debug pour le rendu physique.
 *
 * Chaque propriété contrôle l'affichage d'une couche d'information :
 * - Les flags `draw*` correspondent aux options du [com.badlogic.gdx.physics.box2d.Box2DDebugRenderer].
 * - Les flags `show*` contrôlent les vecteurs et overlays du [HudRenderer].
 */
data class DebugDrawFlags(
    // --- Box2DDebugRenderer ---
    var drawBodies: Boolean = true,
    var drawJoints: Boolean = true,
    var drawAABBs: Boolean = false,
    var drawInactiveBodies: Boolean = true,
    var drawVelocities: Boolean = true,
    var drawContacts: Boolean = true,

    // --- HudRenderer : vecteurs monde ---
    var showVelocityVectors: Boolean = true,
    var showGravityVectors: Boolean = true,

    // --- HudRenderer : overlay texte ---
    var showOverlay: Boolean = true,
    var showBeamJointAnalysis: Boolean = true
)
