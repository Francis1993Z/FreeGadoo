# Implémentation : Mécanique Structurelle des Poutres (Indépendance de la Résolution)

## 🎯 Le Problème Actuel  
Dans une simulation discrète (Mass-Spring System), augmenter le nombre de segments $N$ d'une poutre diminue artificiellement sa rigidité globale. Pour qu'une poutre multi-segments conserve la même rigidité qu'une poutre à un seul segment, la raideur des joints devrait augmenter de façon exponentielle, ce qui fait crasher le solveur de Box2D (limite de `frequencyHz`).

## 💡 La Solution : Théorie des Poutres d'Euler-Bernoulli  
Au lieu de se fier aux ressorts de Box2D pour déterminer **quand** la poutre plie ou casse, nous allons calculer le **Couple de Flexion Limite (Torque)** exact que la matière peut supporter, en fonction de son épaisseur réelle et de sa résistance en Mégapascals (MPa).

Ainsi, une poutre de 10 cm d'épaisseur cassera sous la même force, qu'elle soit composée de 2 segments ou de 50 segments.

---

## 🧮 Mathématiques et Équations

La contrainte maximale de flexion $\sigma$ (en Pascals) dans une poutre rectangulaire est donnée par :  
$$\sigma = \frac{M \cdot y}{I}$$

Où :  
* $M$ est le moment fléchissant (le "Torque" dans Box2D, en $N \cdot m$).  
* $I$ est le moment quadratique de la section transversale (en $m^4$).  
* $y$ est la distance entre la fibre neutre (le centre) et la fibre extrême (le bord de la poutre).

Pour une poutre rectangulaire 2D d'épaisseur $h$ (thickness) et de profondeur arbitraire $b$ (fixée à 1 mètre en 2D) :  
* $I = \frac{b \cdot h^3}{12}$  
* $y = \frac{h}{2}$

**L'équation inversée pour Box2D :**  
Pour trouver le couple limite $T\_{limite}$ (Torque) à fournir à notre \`BeamJoint\` :  
$$T\_{limite} = \frac{\sigma \cdot I}{y} = \sigma \cdot \frac{b \cdot h^2}{6}$$

*(Note: $\cdot$ sera fourni en Mégapascals (MPa), il faudra le multiplier par $10^6$ pour avoir des Pascals).*

---

## 📋 Plan d'Action (Tâches de Code)

### Tâche 1 : Mettre à jour `MaterialProperties.kt`  
Passer des valeurs arbitraires à de vraies grandeurs physiques (MPa).  
- [ ] Remplacer `yieldStrength` et `ultimateStrength` par `yieldStressMPa` et `ultimateStressMPa`.  
- [ ] (Optionnel) Ajouter `youngModulusGPa` pour la référence physique.  
- [ ] Conserver `frequencyHz` uniquement pour l'aspect visuel de l'élasticité vibratoire.

```kotlin  
sealed class MaterialProperties(  
    val density: Float,           // kg/m³  
    val frequencyHz: Float,       // Hz (Visuel uniquement, < 30Hz)  
    val dampingRatio: Float,  
    val yieldStressMPa: Float,    // Limite élastique (Mégapascals)  
    val ultimateStressMPa: Float, // Limite de rupture (Mégapascals)  
    val plasticRate: Float = 0.0002f  
) {  
    // Acier A36 standard  
    object Steel : MaterialProperties(7850f, 20f, 0.3f, 250f, 400f)  
    // Aluminium 6061-T6  
    object Aluminum : MaterialProperties(2700f, 15f, 0.4f, 276f, 310f)  
    // Bois (Chêne)  
    object Wood : MaterialProperties(750f, 10f, 0.8f, 30f, 45f)  
}
```
### **Tâche 2 : Mettre à jour le wrapper BeamJoint.kt**

Le calcul du Torque nécessite l'épaisseur de la poutre. Ce calcul doit être fait **une seule fois** à la création, et stocké dans le wrapper pour ne pas surcharger la boucle de simulation.

* [ ] Ajouter les propriétés pré-calculées yieldTorque et ultimateTorque.

```kotlin
data class BeamJoint(  
    var joint: WeldJoint,  
    val material: MaterialProperties,  
    val yieldTorque: Float,      // Pré-calculé en N·m  
    val ultimateTorque: Float,   // Pré-calculé en N·m  
    var plasticAngle: Float = 0f,  
    var markedForDestruction: Boolean = false  
)
```
### **Tâche 3 : Mettre à jour JointFactory.kt**

C'est ici que la magie opère. Il faut passer l'épaisseur (thickness) de la poutre à la fonction weldBeamSegments pour qu'elle puisse calculer l'équation d'Euler-Bernoulli.

* [ ] Ajouter le paramètre thickness: Float à weldBeamSegments.  
* [ ] Calculer $I$, $y$, et les Torques.

```kotlin

fun weldBeamSegments(  
    physicsWorld: PhysicsWorld,  
    segments: List<Body>,  
    material: MaterialProperties,  
    thickness: Float // <--- NOUVEAU  
): List<BeamJoint> {  
      
    // CALCUL PHYSIQUE (Formule de flexion)  
    val b = 1.0f // Profondeur z arbitraire en 2D  
    val h = thickness  
    val I = (b * Math.pow(h.toDouble(), 3.0)).toFloat() / 12f  
    val y = h / 2f  
      
    // Conversion MPa -> Pa (* 1\_000\_000)  
    val yieldTorque = ((material.yieldStressMPa * 1_000_000f) * I) / y  
    val ultimateTorque = ((material.ultimateStressMPa * 1_000_000f) * I) / y

    // ... boucle de création des WeldJoint ...  
      
    // Au moment de créer le wrapper :  
    BeamJoint(  
        joint = weldJoint,   
        material = material,  
        yieldTorque = yieldTorque,  
        ultimateTorque = ultimateTorque  
    )  
}
```
*(Attention : Ne pas oublier de passer le thickness depuis BodyFactory.createSegmentedBeam vers JointFactory.weldBeamSegments).*

### **Tâche 4 : Mettre à jour le Stress System (SimulationScreen.kt)**

La boucle de simulation n'a plus besoin de connaître les propriétés du matériau, elle lit directement les limites de Torque calculées pour ce joint spécifique.

* [ ] Dans checkBeamStress(), remplacer bj.material.ultimateStrength par bj.ultimateTorque.  
* [ ] Remplacer bj.material.yieldStrength par bj.yieldTorque.

```kotlin

// Extrait de checkBeamStress()  
val torque = bj.joint.getReactionTorque(1f / timeStep)  
val absTorque = kotlin.math.abs(torque)

when {  
    // Rupture  
    absTorque > bj.ultimateTorque -> { ... }  
      
    // Plasticité  
    absTorque > bj.yieldTorque -> {   
        val overshoot = absTorque - bj.yieldTorque  
        // ... suite du code de recréation ...  
    }  
}
```

## ---

**✅ Résultat attendu**

Avec cette architecture :

1. Une poutre de 20cm d'épaisseur sera exponentiellement plus solide qu'une poutre de 5cm, respectant la mécanique réelle ($h^2$).  
2. Découper une poutre de 10m en 5, 20 ou 100 segments ne changera strictement rien à la force nécessaire pour la plier ou la casser. La résolution n'affecte plus la physique, seulement le rendu visuel !

