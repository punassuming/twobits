package dev.scrybe.core.model

/**
 * Scrybe's on-device speech-to-text models. The catalog moved to the shared local-models module
 * so Ruled transcribes with the same models; Scrybe keeps its historical name for it, which is
 * also the persisted preference key.
 */
typealias LocalWhisperModel = com.twobits.core.localmodels.SpeechModel

/** Which sherpa-onnx recognizer a speech model's files are built for. */
typealias SpeechEngineKind = com.twobits.core.localmodels.SpeechEngineKind
