package io.github.some_example_name.screen

import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.scenes.scene2d.Stage
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener
import com.kotcrab.vis.ui.widget.VisDialog
import com.kotcrab.vis.ui.widget.VisLabel
import com.kotcrab.vis.ui.widget.VisSelectBox
import com.kotcrab.vis.ui.widget.VisSlider
import com.kotcrab.vis.ui.widget.VisTable
import com.kotcrab.vis.ui.widget.VisTextButton
import io.github.some_example_name.sim.MaterialProperties

/**
 * Résultat complet de la configuration utilisateur pour une grille destructible.
 */
data class GridCreationParams(
    val material: MaterialProperties,
    val cols: Int,
    val rows: Int
)

/**
 * Fenêtre modale VisUI pour configurer les propriétés d'une grille destructible
 * (réseau cristallin 2D) avant sa création dans le monde physique.
 *
 * @param start     Coin de départ du rectangle tracé (coordonnées monde).
 * @param end       Coin d'arrivée du rectangle tracé (coordonnées monde).
 * @param onConfirm Callback avec les paramètres complets choisis par l'utilisateur.
 */
class GridPropertiesDialog(
    private val start: Vector2,
    private val end: Vector2,
    private val onConfirm: (GridCreationParams) -> Unit
) : VisDialog("Propriétés de la Grille") {

    private data class MaterialEntry(val name: String, val material: MaterialProperties) {
        override fun toString(): String = name
    }

    private val materialSelect: VisSelectBox<MaterialEntry>
    private val colsSlider: VisSlider
    private val colsLabel: VisLabel
    private val rowsSlider: VisSlider
    private val rowsLabel: VisLabel

    init {
        isModal = true
        isMovable = true
        isResizable = false

        // ---- Infos du rectangle tracé ----
        val width = kotlin.math.abs(end.x - start.x)
        val height = kotlin.math.abs(end.y - start.y)

        val infoTable = VisTable(true)
        infoTable.add(VisLabel("Largeur : ${"%.2f".format(width)} m")).left().row()
        infoTable.add(VisLabel("Hauteur : ${"%.2f".format(height)} m")).left().row()
        contentTable.add(infoTable).expandX().fillX().padBottom(8f).row()

        // ---- Matériau ----
        val matEntries = arrayOf(
            MaterialEntry("Acier (A36)", MaterialProperties.Steel),
            MaterialEntry("Aluminium (6061-T6)", MaterialProperties.Aluminum),
            MaterialEntry("Bois (Chêne)", MaterialProperties.Wood)
        )
        materialSelect = VisSelectBox<MaterialEntry>()
        materialSelect.setItems(*matEntries)
        materialSelect.selected = matEntries[0]

        val matRow = VisTable(true)
        matRow.add(VisLabel("Matériau :")).left().padRight(8f)
        matRow.add(materialSelect).expandX().fillX()
        contentTable.add(matRow).expandX().fillX().padBottom(4f).row()

        // ---- Colonnes ----
        colsSlider = VisSlider(2f, 15f, 1f, false)
        colsSlider.value = 5f
        colsLabel = VisLabel("5")

        colsSlider.addListener(object : ChangeListener() {
            override fun changed(event: ChangeEvent?, actor: com.badlogic.gdx.scenes.scene2d.Actor?) {
                colsLabel.setText("${colsSlider.value.toInt()}")
            }
        })

        val colsRow = VisTable(true)
        colsRow.add(VisLabel("Colonnes :")).left().padRight(8f)
        colsRow.add(colsSlider).expandX().fillX().padRight(4f)
        colsRow.add(colsLabel).width(30f)
        contentTable.add(colsRow).expandX().fillX().padBottom(4f).row()

        // ---- Lignes ----
        rowsSlider = VisSlider(2f, 15f, 1f, false)
        rowsSlider.value = 5f
        rowsLabel = VisLabel("5")

        rowsSlider.addListener(object : ChangeListener() {
            override fun changed(event: ChangeEvent?, actor: com.badlogic.gdx.scenes.scene2d.Actor?) {
                rowsLabel.setText("${rowsSlider.value.toInt()}")
            }
        })

        val rowsRow = VisTable(true)
        rowsRow.add(VisLabel("Lignes :")).left().padRight(8f)
        rowsRow.add(rowsSlider).expandX().fillX().padRight(4f)
        rowsRow.add(rowsLabel).width(30f)
        contentTable.add(rowsRow).expandX().fillX().padBottom(8f).row()

        // ---- Boutons ----
        val createBtn = VisTextButton("Créer")
        createBtn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
            override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                onConfirm(GridCreationParams(
                    material = materialSelect.selected.material,
                    cols = colsSlider.value.toInt(),
                    rows = rowsSlider.value.toInt()
                ))
                hide()
            }
        })

        val cancelBtn = VisTextButton("Annuler")
        cancelBtn.addListener(object : com.badlogic.gdx.scenes.scene2d.utils.ClickListener() {
            override fun clicked(event: com.badlogic.gdx.scenes.scene2d.InputEvent?, x: Float, y: Float) {
                hide()
            }
        })

        buttonsTable.add(createBtn).padRight(8f)
        buttonsTable.add(cancelBtn)

        pack()
        centerWindow()
    }

    /**
     * Affiche le dialog sur le [Stage] donné, centré à l'écran.
     */
    fun showOn(stage: Stage) {
        show(stage)
        setPosition(
            (stage.width - width) / 2f,
            (stage.height - height) / 2f
        )
    }
}
