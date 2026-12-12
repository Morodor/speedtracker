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
                    "Agrupa movimientos balísticos y olímpicos (Arranque, Cargada, Envión y tirones) donde la barra debe superar una altura crítica en una ventana de milisegundos.\n" +
                    "• Métrica clave: Velocidad Pico (PV en m/s) durante la triple extensión.\n" +
                    "• Umbral técnico (1RM): 1.25 – 1.85 m/s según el levantamiento (ej. Snatch ≈ 1.65 m/s, Clean ≈ 1.45 m/s, Power variants ≥ 1.70 m/s).\n" +
                    "• Fundamento: Gourgoulis (2009), Harbili (2012), Nagao (2019), Suchomel (2015, 2024) y Soriano (2024)."
            VBTExerciseFamily.HILL_TRADITIONAL ->
                "Ley de Hill (Fuerza Tradicional)" to
                    "Basada en la ley hiperbólica fuerza–velocidad de A. V. Hill (1938): a mayor carga relativa (%1RM), menor es la velocidad de acortamiento muscular y mayor el tiempo bajo tensión.\n" +
                    "• Métrica clave: Velocidad Media Propulsiva (VMP en m/s), descartando la fase de frenado final.\n" +
                    "• Umbral de 1RM: 0.15 – 0.35 m/s (Sentadilla ≈ 0.30, Front Squat ≈ 0.32, Press Banca ≈ 0.17, Peso Muerto ≈ 0.15, Hip Thrust ≈ 0.24, Press Militar ≈ 0.20).\n" +
                    "• Fundamento: Hill (1938), González-Badillo & Sánchez-Medina (2010), Martínez-Cava (2019), Benavides-Ubric (2020) y Nieto-Acevedo (2023)."
        }
    }
}
