package io.github.some_example_name.sim

/**
 * Propriétés physiques d'un matériau structurel pour poutres segmentées.
 *
 * @param density          Densité (kg/m²) utilisée pour les fixtures des segments.
 * @param frequencyHz      Rigidité du WeldJoint élastique (Hz). **Doit rester < 30 Hz**
 *                         (moitié du timestep de simulation à 60 Hz, sinon instabilité du solver).
 * @param dampingRatio     Amortissement du WeldJoint [0 = élastique pur, 1 = amorti critique].
 * @param yieldStrength    Couple (N·m) au-delà duquel débute la déformation permanente (plasticité).
 * @param ultimateStrength Couple (N·m) au-delà duquel le joint se rompt (fracture).
 * @param plasticRate      Fraction du dépassement de [yieldStrength] convertie en angle plastique
 *                         par pas de simulation. Contrôle la vitesse de fluage.
 */
sealed class MaterialProperties(
    val density: Float,
    val frequencyHz: Float,
    val dampingRatio: Float,
    val yieldStrength: Float,
    val ultimateStrength: Float,
    val plasticRate: Float = 0.0002f
) {
    /** Acier structurel : rigide, forte résistance avant rupture fragile. */
    object Steel : MaterialProperties(
        density          = 7.85f,
        frequencyHz      = 20f,
        dampingRatio     = 0.3f,
        yieldStrength    = 80f,
        ultimateStrength = 200f,
        plasticRate      = 0.0001f
    )

    /** Aluminium : léger, plus souple, se déforme davantage avant de casser. */
    object Aluminum : MaterialProperties(
        density          = 2.70f,
        frequencyHz      = 15f,
        dampingRatio     = 0.4f,
        yieldStrength    = 40f,
        ultimateStrength = 100f,
        plasticRate      = 0.0002f
    )
}
