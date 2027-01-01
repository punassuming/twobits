package com.twobits.ruled.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.twobits.appkit.ai.OnDeviceSpeech
import com.twobits.core.localmodels.SpeechModel
import com.twobits.speech.PhoneSpeech
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.Locale

/**
 * Ruled's classes transcribed on the phone, with Scrybe's models and pipeline (the shared speech
 * module). The person picks the model in settings; English Whisper Base is the default, since
 * most classes are in English and it's far more accurate than Tiny at twice the size.
 */
class RuledSpeech(
    val phone: PhoneSpeech,
    private val dataStore: DataStore<Preferences>,
) : OnDeviceSpeech {
    val preferred: Flow<SpeechModel> = dataStore.data.map { prefs -> prefs[KEY]?.let(SpeechModel::fromName) ?: DEFAULT }

    suspend fun choose(model: SpeechModel) {
        dataStore.edit { it[KEY] = model.name }
    }

    override fun ready(): Boolean = phone.readyModel() != null

    /** In the phone's language, so a multilingual model hears a Spanish class as Spanish. */
    override suspend fun transcribe(audio: File): String = phone.transcribe(audio, preferred.first(), spokenLanguages = Locale.getDefault().getDisplayLanguage(Locale.ENGLISH))

    companion object {
        val DEFAULT = SpeechModel.BASE_EN
        private val KEY = stringPreferencesKey("speech_model")
    }
}
