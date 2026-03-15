package io.github.some_example_name.screen

/**
 * Mode d'interaction actif dans l'éditeur.
 *
 * Détermine comment [MouseInteractionHandler] interprète les événements
 * clic gauche / glisser / relâcher.
 */
enum class ToolMode {
    /** Mode par défaut : attraper et déplacer des corps via MouseJoint. */
    DRAG_BODY,

    /** Mode création : dessiner une poutre par clic & glisse. */
    DRAW_BEAM,

    /** Mode placement : spawner une boîte à chaque clic gauche. */
    SPAWN_BOX,

    /** Mode création : dessiner un rectangle destructible (réseau cristallin 2D) par clic & glisse. */
    DRAW_GRID,

    /** Mode suppression : dessiner un rectangle pour supprimer les corps dans la zone. */
    DELETE_AREA
}
