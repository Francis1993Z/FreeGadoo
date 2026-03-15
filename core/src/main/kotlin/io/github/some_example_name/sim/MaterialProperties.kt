package io.github.some_example_name.sim

/**
 * Propriétés physiques d'un matériau structurel pour poutres segmentées.
 *
 * @param density            Densité (kg/m²) utilisée pour les fixtures Box2D des segments.
 * @param realDensityKgM3    Densité réelle du matériau en 3D (kg/m³). Sert au calcul de la
 *                           profondeur effective `b = density / realDensityKgM3` dans la
 *                           formule d'Euler-Bernoulli, pour que les torques limites soient
 *                           cohérents avec l'échelle de forces du monde Box2D 2D.
 * @param frequencyHz        Fréquence du WeldJoint (Hz). **Fixée à 0f** pour désactiver
 *                           totalement l'élasticité native de Box2D (Soft Constraint).
 *                           Un joint rigide (0 Hz) force le solveur à générer un
 *                           ReactionTorque élevé, ce qui déclenche notre algorithme
 *                           de plasticité/rupture personnalisé dans `checkBeamStress()`.
 *                           Avec une fréquence > 0, Box2D absorbe le choc en pliant
 *                           élastiquement et le torque reste trop bas pour atteindre
 *                           le seuil `yieldTorque`.
 * @param dampingRatio       Amortissement du WeldJoint [0 = élastique pur, 1 = amorti critique].
 * @param yieldStressMPa     Limite élastique en Mégapascals (MPa). Au-delà, débute la déformation permanente.
 * @param ultimateStressMPa  Limite de rupture en Mégapascals (MPa). Au-delà, le matériau se rompt.
 * @param plasticRate        Fraction du dépassement de [yieldStressMPa] convertie en angle plastique
 *                           par pas de simulation. Contrôle la vitesse de fluage.
 */
sealed class MaterialProperties(
    val density: Float,
    val realDensityKgM3: Float,
    val frequencyHz: Float,
    val dampingRatio: Float,
    val yieldStressMPa: Float,
    val ultimateStressMPa: Float,
    val plasticRate: Float = 0.0002f
) {
    /** Acier structurel A36 : rigide, forte résistance avant rupture fragile. */
    object Steel : MaterialProperties(
        density            = 7.85f,
        realDensityKgM3    = 7850f,
        frequencyHz        = 0f,
        dampingRatio       = 0.3f,
        yieldStressMPa     = 250f,
        ultimateStressMPa  = 400f,
        plasticRate        = 0.0001f
    )

    /** Aluminium 6061-T6 : léger, plus souple, se déforme davantage avant de casser. */
    object Aluminum : MaterialProperties(
        density            = 2.70f,
        realDensityKgM3    = 2700f,
        frequencyHz        = 0f,
        dampingRatio       = 0.4f,
        yieldStressMPa     = 276f,
        ultimateStressMPa  = 310f,
        plasticRate        = 0.0002f
    )

    /** Bois (Chêne) : léger, faible résistance, grande déformation plastique. */
    object Wood : MaterialProperties(
        density            = 0.75f,
        realDensityKgM3    = 750f,
        frequencyHz        = 0f,
        dampingRatio       = 0.8f,
        yieldStressMPa     = 30f,
        ultimateStressMPa  = 45f,
        plasticRate        = 0.0003f
    )
}
