package io.github.some_example_name.sim

import com.badlogic.gdx.physics.box2d.joints.WeldJoint

/**
 * Wrapper autour d'un [WeldJoint] qui transporte les propriétés du matériau
 * et l'état de déformation pour le système de contraintes.
 *
 * Le champ [joint] est un **var** car la plasticité nécessite de détruire
 * l'ancien joint et d'en créer un nouveau avec un [referenceAngle] modifié
 * (gdx-box2d n'expose pas de mutateur pour cette propriété).
 *
 * @param joint                 Joint Box2D actif entre deux segments adjacents.
 * @param material              Propriétés du matériau (seuils, fréquence, etc.).
 * @param yieldTorque           Couple limite élastique (N·m) pré-calculé selon Euler-Bernoulli.
 * @param ultimateTorque        Couple limite de rupture (N·m) pré-calculé selon Euler-Bernoulli.
 * @param plasticAngle          Déformation angulaire permanente accumulée (radians).
 * @param markedForDestruction  `true` si le joint doit être détruit à la fin du pas en cours.
 */
data class BeamJoint(
    var joint: WeldJoint,
    val material: MaterialProperties,
    val yieldTorque: Float,
    val ultimateTorque: Float,
    var plasticAngle: Float = 0f,
    var markedForDestruction: Boolean = false
)
