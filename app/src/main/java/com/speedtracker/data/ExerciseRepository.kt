package com.speedtracker.data

import android.content.Context
import com.speedtracker.core.math.VBTExerciseFamily
import com.speedtracker.core.math.VBTExerciseModel

data class ExerciseCustomization(
    val customName: String,
    val customDescription: String,
    val customMvt: Double,
    val isCustomized: Boolean
)

object ExerciseRepository {
    private const val PREFS_NAME = "speed_tracker_exercise_custom_prefs"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getDefaultDescription(model: VBTExerciseModel): String {
        return when (model) {
            VBTExerciseModel.SNATCH_FLOOR -> "Levantamiento completo desde el suelo hasta recepción sobre la cabeza en sentadilla profunda. Máxima explosividad y coordinación."
            VBTExerciseModel.HANG_SNATCH -> "Arranque iniciando desde suspensión (encima de rodillas), enfatizando el segundo tirón y la velocidad de entrada."
            VBTExerciseModel.BELOW_KNEE_HANG_SNATCH -> "Arranque colgante bajo rodillas; mejora la transición del primer al segundo tirón y el control postural."
            VBTExerciseModel.POWER_SNATCH -> "Variante de arranque con recepción por encima del paralelo; prioriza la aceleración vertical y potencia pico."
            VBTExerciseModel.HANG_POWER_SNATCH -> "Arranque de potencia desde suspensión; excelente para desarrollar RFD y velocidad de extensión de cadera."
            VBTExerciseModel.BLOCK_SNATCH -> "Arranque partiendo desde bloques; elimina el ciclo estiramiento-acortamiento y desarrolla fuerza inicial pura."
            VBTExerciseModel.BLOCK_POWER_SNATCH -> "Arranque de potencia desde bloques; entrena la aceleración explosiva desde posición estática."
            VBTExerciseModel.MUSCLE_SNATCH -> "Arranque sin flexión de piernas en recepción; fortalece la extensión completa y el tirón superior de brazos."
            VBTExerciseModel.CLEAN_FLOOR -> "Cargada completa desde el suelo hasta los hombros en sentadilla frontal profunda."
            VBTExerciseModel.HANG_CLEAN -> "Cargada desde suspensión sobre rodillas; enfatiza la triple extensión rápida y el recobro bajo la barra."
            VBTExerciseModel.BELOW_KNEE_HANG_CLEAN -> "Cargada colgante bajo rodillas; entrena el paso de rodillas y la verticalidad del torso."
            VBTExerciseModel.POWER_CLEAN -> "Cargada con recepción alta; ideal para medir potencia pico y transferencia atlética."
            VBTExerciseModel.HANG_POWER_CLEAN -> "Cargada de potencia desde suspensión; enfoque directo en aceleración del segundo tirón."
            VBTExerciseModel.BLOCK_CLEAN -> "Cargada desde bloques; potencia el arranque concéntrico sin impulso excéntrico previo."
            VBTExerciseModel.BLOCK_POWER_CLEAN -> "Cargada de potencia desde bloques; excelente para velocidad máxima de barra con cargas medias."
            VBTExerciseModel.MUSCLE_CLEAN -> "Cargada sin entrada en sentadilla; refuerza la fase de tracción alta y rotación de codos."
            VBTExerciseModel.CLEAN_AND_JERK -> "Movimiento olímpico completo compuesto por Cargada + Envión sobre la cabeza."
            VBTExerciseModel.JERK -> "Empuje explosivo desde los hombros hasta bloqueo total sobre la cabeza."
            VBTExerciseModel.PUSH_JERK -> "Envión con recepción en media sentadilla sin tijera; enfatiza el empuje vertical."
            VBTExerciseModel.SPLIT_JERK -> "Envión clásico con recepción en tijera (split); máxima estabilidad con cargas cercanas al 1RM."
            VBTExerciseModel.POWER_JERK -> "Envión de potencia con recepción alta; enfocado en velocidad de salida desde el dip."
            VBTExerciseModel.PUSH_PRESS -> "Empuje estricto tras impulso corto de piernas sin volver a flexionar en la recepción."
            VBTExerciseModel.BTN_PUSH_PRESS -> "Push Press tras nuca; mejora la línea vertical de empuje y estabilidad escapular."
            VBTExerciseModel.BTN_JERK -> "Envión tras nuca; entrena la trayectoria vertical pura y la fijación sobre la cabeza."
            VBTExerciseModel.OVERHEAD_SQUAT -> "Sentadilla profunda sosteniendo la barra sobre la cabeza; mide fuerza, movilidad y estabilidad en recepción."
            VBTExerciseModel.SNATCH_BALANCE -> "Caída rápida bajo la barra desde los hombros a sentadilla de arranque; entrena velocidad de entrada."
            VBTExerciseModel.DROP_SNATCH -> "Entrada directa bajo la barra sin impulso previo de piernas; máxima velocidad de descenso."
            VBTExerciseModel.SOTS_PRESS -> "Press militar desde el fondo de la sentadilla; fuerza y movilidad torácica extrema."
            VBTExerciseModel.SNATCH_PULL -> "Tirón completo de arranque con agarre ancho; desarrolla fuerza y velocidad del primer y segundo tirón."
            VBTExerciseModel.SNATCH_HIGH_PULL -> "Tirón alto de arranque; prolonga la aceleración de la barra hacia el pecho."
            VBTExerciseModel.HANG_SNATCH_PULL -> "Tirón de arranque desde suspensión; foco en explosividad de cadera."
            VBTExerciseModel.BLOCK_SNATCH_PULL -> "Tirón de arranque desde bloques; sobrecarga el segundo tirón sin fatiga lumbar previa."
            VBTExerciseModel.CLEAN_PULL -> "Tirón completo de cargada con sobrecarga; mejora la fuerza máxima de tracción."
            VBTExerciseModel.CLEAN_HIGH_PULL -> "Tirón alto de cargada; entrena la velocidad pico y elevación de hombros."
            VBTExerciseModel.HANG_CLEAN_PULL -> "Tirón de cargada desde suspensión; refuerza la aceleración sobre rodillas."
            VBTExerciseModel.BLOCK_CLEAN_PULL -> "Tirón de cargada desde bloques; potencia concéntrica pura en el segundo tirón."
            VBTExerciseModel.SQUAT -> "Sentadilla trasera tradicional; ejercicio base de fuerza de tren inferior medido por Velocidad Media Propulsiva (VMP • Ley de Hill)."
            VBTExerciseModel.FRONT_SQUAT -> "Sentadilla frontal con barra sobre deltoides; transferencia directa a la cargada y postura erguida (VMP)."
            VBTExerciseModel.BENCH_PRESS -> "Press de banca horizontal; estándar VBT de empuje de tren superior con perfil carga-velocidad preciso (VMP)."
            VBTExerciseModel.DEADLIFT -> "Peso muerto desde el suelo; fuerza máxima de cadena posterior medida por Velocidad Media Propulsiva (VMP)."
            VBTExerciseModel.HIP_THRUST -> "Empuje de cadera con barra; fuerza concéntrica horizontal de extensión de cadera (VMP ≈ 0.24 m/s al 1RM)."
            VBTExerciseModel.OVERHEAD_PRESS -> "Press militar estricto de pie; fuerza concéntrica vertical de hombros y tronco (VMP ≈ 0.20 m/s al 1RM)."
        }
    }

    fun getCustomization(context: Context, model: VBTExerciseModel): ExerciseCustomization {
        val p = prefs(context)
        val key = model.name
        val customName = p.getString("${key}_name", null)?.takeIf { it.isNotBlank() }
        val customDesc = p.getString("${key}_desc", null)?.takeIf { it.isNotBlank() }
        val hasMvt = p.contains("${key}_mvt")
        val customMvt = if (hasMvt) p.getFloat("${key}_mvt", model.mvt.toFloat()).toDouble() else model.mvt
        val customized = customName != null || customDesc != null || hasMvt
        return ExerciseCustomization(
            customName = customName ?: model.displayName,
            customDescription = customDesc ?: getDefaultDescription(model),
            customMvt = customMvt,
            isCustomized = customized
        )
    }

    fun getDisplayName(context: Context, model: VBTExerciseModel): String =
        getCustomization(context, model).customName

    fun getShortName(context: Context, model: VBTExerciseModel): String =
        getDisplayName(context, model).substringBefore(" (").trim()

    fun getMvt(context: Context, model: VBTExerciseModel): Double =
        getCustomization(context, model).customMvt

    fun saveCustomization(
        context: Context,
        model: VBTExerciseModel,
        name: String,
        description: String,
        mvt: Double
    ) {
        val key = model.name
        prefs(context).edit()
            .putString("${key}_name", name.trim().ifBlank { model.displayName })
            .putString("${key}_desc", description.trim().ifBlank { getDefaultDescription(model) })
            .putFloat("${key}_mvt", mvt.coerceIn(0.05, 2.50).toFloat())
            .apply()
    }

    fun resetExercise(context: Context, model: VBTExerciseModel) {
        val key = model.name
        prefs(context).edit()
            .remove("${key}_name")
            .remove("${key}_desc")
            .remove("${key}_mvt")
            .apply()
    }

    fun resetAll(context: Context) {
        prefs(context).edit().clear().apply()
    }

    fun getFamilyExplanation(family: VBTExerciseFamily): Pair<String, String> {
        return when (family) {
            VBTExerciseFamily.DLP_OLYMPIC ->
                "DLP (Derivados del Levantamiento Olímpico)" to
                    "Evalúa movimientos balísticos y olímpicos usando Velocidad Pico (PV en m/s). Sus umbrales técnicos de 1RM se sitúan entre 1.25 y 1.85 m/s de Velocidad Pico (Gourgoulis, Harbili, Nagao, Suchomel y Soriano)."
            VBTExerciseFamily.HILL_TRADITIONAL ->
                "Ley de Hill (Fuerza Tradicional)" to
                    "Basada en la relación fuerza-velocidad de Hill y los estudios de González-Badillo y Sánchez-Medina. Utiliza Velocidad Media Propulsiva (VMP: 0.15–0.35 m/s al 1RM) en Sentadilla, Press Banca, Peso Muerto, Hip Thrust y Press Militar."
        }
    }
}
