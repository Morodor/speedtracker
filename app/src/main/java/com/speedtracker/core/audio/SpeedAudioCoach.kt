package com.speedtracker.core.audio

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Perfiles originales de Coach VBT por voz (100% libres de derechos de autor).
 * El usuario puede elegir el estilo de retroalimentación y personalizar las frases
 * usando {vel} (velocidad medida) y {loss} (% de pérdida de velocidad).
 */
enum class VoiceCoachProfile(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val emoji: String,
    val pitch: Float,
    val speechRate: Float,
    val defaultFastTemplate: String,
    val defaultNormalTemplate: String,
    val defaultSlowCutoffTemplate: String
) {
    VOZ_HOMBRE(
        id = "HOMBRE",
        displayName = "Voz Hombre",
        subtitle = "Solo velocidad • Tono masculino",
        emoji = "👨",
        pitch = 0.84f,
        speechRate = 1.12f,
        defaultFastTemplate = "{vel}",
        defaultNormalTemplate = "{vel}",
        defaultSlowCutoffTemplate = "{vel}"
    ),
    VOZ_MUJER(
        id = "MUJER",
        displayName = "Voz Mujer",
        subtitle = "Solo velocidad • Tono femenino",
        emoji = "👩",
        pitch = 1.16f,
        speechRate = 1.12f,
        defaultFastTemplate = "{vel}",
        defaultNormalTemplate = "{vel}",
        defaultSlowCutoffTemplate = "{vel}"
    ),
    MUTED(
        id = "MUTED",
        displayName = "Silencio",
        subtitle = "Solo lectura visual en pantalla",
        emoji = "🔇",
        pitch = 1.0f,
        speechRate = 1.0f,
        defaultFastTemplate = "",
        defaultNormalTemplate = "",
        defaultSlowCutoffTemplate = ""
    );

    companion object {
        fun fromId(id: String?): VoiceCoachProfile {
            return values().find { it.id == id } ?: VOZ_HOMBRE
        }
    }
}

class SpeedAudioCoach(context: Context) : TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var isReady = false
    private val prefs = context.getSharedPreferences("speed_audio_coach_prefs", Context.MODE_PRIVATE)

    var fastRepThresholdMps: Double
        get() = prefs.getFloat("fast_rep_threshold_mps", 1.15f).toDouble()
        set(value) {
            prefs.edit().putFloat("fast_rep_threshold_mps", value.toFloat()).apply()
        }

    var speakPeakVelocity: Boolean
        get() = prefs.getBoolean("speak_peak_velocity", true)
        set(value) {
            prefs.edit().putBoolean("speak_peak_velocity", value).apply()
        }

    var currentProfile: VoiceCoachProfile
        get() = VoiceCoachProfile.fromId(prefs.getString("selected_voice_profile", VoiceCoachProfile.VOZ_HOMBRE.id))
        set(profile) {
            prefs.edit().putString("selected_voice_profile", profile.id).apply()
            applyVoiceProfileSettings(profile)
        }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val candidateLocales = listOf(
                Locale("es", "MX"),
                Locale("es", "US"),
                Locale("es", "419"),
                Locale("es", "CL"),
                Locale("es", "AR"),
                Locale("es", "CO"),
                Locale("es")
            )
            var appliedLocale: Locale? = null
            for (loc in candidateLocales) {
                val res = tts?.setLanguage(loc)
                if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) {
                    appliedLocale = loc
                    break
                }
            }
            if (appliedLocale == null) {
                tts?.language = Locale.getDefault()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                try {
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    tts?.setAudioAttributes(attrs)
                } catch (_: Exception) {}
            }

            applyVoiceProfileSettings(currentProfile)
            isReady = true
        }
    }

    private fun isVoiceLocallyInstalled(v: Voice): Boolean {
        if (v.isNetworkConnectionRequired) return false
        val notInstalled = v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
        return !notInstalled
    }

    private fun isLatinAmericanSpanish(v: Voice): Boolean {
        if (!v.locale.language.equals("es", ignoreCase = true)) return false
        val country = v.locale.country.uppercase(Locale.US)
        val nameLower = v.name.lowercase(Locale.US)
        if (country == "ES" || nameLower.startsWith("es-es")) return false
        val latamCountries = setOf(
            "US", "MX", "419", "CL", "AR", "CO", "PE", "VE", "EC",
            "GT", "CU", "BO", "DO", "HN", "PY", "SV", "NI", "CR", "PA", "UY", "PR"
        )
        if (country in latamCountries) return true
        return nameLower.startsWith("es-us") ||
            nameLower.startsWith("es-mx") ||
            nameLower.startsWith("es-419") ||
            nameLower.startsWith("es-cl") ||
            nameLower.startsWith("es-ar") ||
            nameLower.startsWith("es-co")
    }

    private fun isMaleVoiceName(rawName: String): Boolean {
        val n = rawName.lowercase(Locale.US)
        return (n.contains("male") && !n.contains("female")) ||
            n.contains("#male") ||
            n.contains("-esd") ||
            n.contains("-esf") ||
            n.contains("-tpd") ||
            n.contains("jorge") ||
            n.contains("pablo") ||
            n.contains("diego") ||
            n.contains("carlos") ||
            n.contains("alonso") ||
            n.contains("-eed") ||
            n.contains("-eef") ||
            n.contains("-eee") ||
            n.contains("-esg")
    }

    private fun isFemaleVoiceName(rawName: String): Boolean {
        val n = rawName.lowercase(Locale.US)
        return n.contains("female") ||
            n.contains("#female") ||
            n.contains("-sfb") ||
            n.contains("-sfa") ||
            n.contains("-tpc") ||
            n.contains("-esc") ||
            n.contains("paulina") ||
            n.contains("monica") ||
            n.contains("elena") ||
            n.contains("lucia") ||
            n.contains("paloma") ||
            n.contains("-eea") ||
            n.contains("-eec")
    }

    private fun voicePreferenceRank(v: Voice, isMale: Boolean): Int {
        val n = v.name.lowercase(Locale.US)
        return if (isMale) {
            when {
                n.contains("-esd") -> 0
                n.contains("-esf") -> 1
                n.contains("-tpd") -> 2
                isMaleVoiceName(n) -> 3
                else -> 4
            }
        } else {
            when {
                n.contains("-sfb") -> 0
                n.contains("-tpc") -> 1
                n.contains("-esc") -> 2
                n.contains("-sfa") -> 3
                isFemaleVoiceName(n) -> 4
                else -> 5
            }
        }
    }

    private fun selectBestSpanishVoice(isMale: Boolean = currentProfile == VoiceCoachProfile.VOZ_HOMBRE): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            try {
                val voices: Set<Voice>? = tts?.voices
                if (!voices.isNullOrEmpty()) {
                    val esVoices = voices.filter { v ->
                        v.locale.language.equals("es", ignoreCase = true)
                    }
                    // Exigir voz instalada localmente; si hay voces latinoamericanas locales, excluir es-ES por completo.
                    val localEsVoices = esVoices.filter(::isVoiceLocallyInstalled)
                    val localLatamVoices = localEsVoices.filter(::isLatinAmericanSpanish)
                    val rawPool = if (localLatamVoices.isNotEmpty()) localLatamVoices else localEsVoices
                    val sortedPool = rawPool.sortedWith(
                        compareBy<Voice> { voicePreferenceRank(it, isMale) }
                            .thenByDescending { it.quality }
                    )

                    val matchedGender = sortedPool.firstOrNull { v ->
                        if (isMale) isMaleVoiceName(v.name) else isFemaleVoiceName(v.name)
                    }

                    val chosen = matchedGender
                        ?: sortedPool.firstOrNull()
                        ?: esVoices.firstOrNull(::isLatinAmericanSpanish)
                        ?: esVoices.firstOrNull()
                    if (chosen != null) {
                        tts?.voice = chosen
                    }
                    return matchedGender != null
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return false
    }

    private fun applyVoiceProfileSettings(profile: VoiceCoachProfile) {
        if (profile == VoiceCoachProfile.MUTED) {
            tts?.setPitch(profile.pitch)
            tts?.setSpeechRate(profile.speechRate)
            return
        }
        val isMale = profile == VoiceCoachProfile.VOZ_HOMBRE
        val foundDedicatedGenderVoice = selectBestSpanishVoice(isMale = isMale)
        // Si hay voz masculina local real, reforzar timbre grave natural (0.88);
        // si el dispositivo solo tiene voz femenina por defecto, bajar pitch a 0.65 para timbre masculino claro.
        val pitchToUse = if (foundDedicatedGenderVoice) {
            if (isMale) 0.88f else 1.05f
        } else {
            if (isMale) 0.65f else 1.15f
        }
        tts?.setPitch(pitchToUse)
        tts?.setSpeechRate(profile.speechRate)
    }

    fun getFastTemplate(profile: VoiceCoachProfile = currentProfile): String {
        return prefs.getString("tpl_fast_${profile.id}", profile.defaultFastTemplate) ?: profile.defaultFastTemplate
    }

    fun getNormalTemplate(profile: VoiceCoachProfile = currentProfile): String {
        return prefs.getString("tpl_normal_${profile.id}", profile.defaultNormalTemplate) ?: profile.defaultNormalTemplate
    }

    fun getSlowCutoffTemplate(profile: VoiceCoachProfile = currentProfile): String {
        return prefs.getString("tpl_slow_${profile.id}", profile.defaultSlowCutoffTemplate) ?: profile.defaultSlowCutoffTemplate
    }

    fun saveCustomTemplates(
        profile: VoiceCoachProfile,
        fastTemplate: String,
        normalTemplate: String,
        slowCutoffTemplate: String
    ) {
        prefs.edit()
            .putString("tpl_fast_${profile.id}", fastTemplate.trim().ifEmpty { profile.defaultFastTemplate })
            .putString("tpl_normal_${profile.id}", normalTemplate.trim().ifEmpty { profile.defaultNormalTemplate })
            .putString("tpl_slow_${profile.id}", slowCutoffTemplate.trim().ifEmpty { profile.defaultSlowCutoffTemplate })
            .apply()
    }

    fun resetProfileToDefault(profile: VoiceCoachProfile) {
        prefs.edit()
            .remove("tpl_fast_${profile.id}")
            .remove("tpl_normal_${profile.id}")
            .remove("tpl_slow_${profile.id}")
            .apply()
    }

    private fun formatVelocityForSpeech(velocity: Double): String {
        val whole = velocity.toInt()
        val decimals = ((velocity - whole) * 100.0).roundToInt().coerceIn(0, 99)
        val decStr = if (decimals < 10) "cero $decimals" else "$decimals"
        return if (whole == 0) "cero punto $decStr" else "$whole punto $decStr"
    }

    fun speakPreview(profile: VoiceCoachProfile, previewType: String = "SLOW") {
        if (!isReady || profile == VoiceCoachProfile.MUTED) return
        applyVoiceProfileSettings(profile)
        val sampleVel = when (previewType) {
            "FAST" -> formatVelocityForSpeech(1.75)
            "NORMAL" -> formatVelocityForSpeech(1.10)
            else -> formatVelocityForSpeech(0.55)
        }
        val template = when (previewType) {
            "FAST" -> getFastTemplate(profile)
            "NORMAL" -> getNormalTemplate(profile)
            else -> getSlowCutoffTemplate(profile)
        }
        val finalSpeech = template
            .replace("{vel}", sampleVel)
            .replace("{loss}", "22")
        tts?.speak(finalSpeech, TextToSpeech.QUEUE_FLUSH, null, "vbt_preview_${Random.nextInt(1000)}")
    }

    private fun fullVolumeParams(): Bundle = Bundle().apply {
        putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
    }

    fun speakVelocity(velocity: Double, label: String? = null) {
        val profile = currentProfile
        if (!isReady || profile == VoiceCoachProfile.MUTED || velocity <= 0.15) return
        applyVoiceProfileSettings(profile)
        val spokenNumber = formatVelocityForSpeech(velocity)
        val text = if (label != null) "$label $spokenNumber" else spokenNumber
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, fullVolumeParams(), "vbt_speed")
    }

    fun speakRepFeedback(
        velocity: Double,
        lossPercent: Double = 0.0,
        isCutoffReached: Boolean = false,
        targetLossPercent: Double? = null
    ) {
        val profile = currentProfile
        if (!isReady || profile == VoiceCoachProfile.MUTED || velocity <= 0.15) return
        applyVoiceProfileSettings(profile)

        val spokenVelocity = formatVelocityForSpeech(velocity)
        tts?.speak(spokenVelocity, TextToSpeech.QUEUE_FLUSH, fullVolumeParams(), "vbt_speed")
    }

    fun speakCutoffAlert() {
        val profile = currentProfile
        if (!isReady || profile == VoiceCoachProfile.MUTED) return
        applyVoiceProfileSettings(profile)
        val text = getSlowCutoffTemplate(profile)
            .replace("{vel}", "")
            .replace("{loss}", "20")
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "vbt_cutoff")
    }

    fun stopSpeaking() {
        try {
            tts?.stop()
        } catch (_: Exception) {}
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
            tts = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
