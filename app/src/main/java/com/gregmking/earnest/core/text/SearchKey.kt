package com.gregmking.earnest.core.text

import java.text.Normalizer

private val Marks = Regex("\\p{Mn}+")
private val NotWords = Regex("[^\\p{L}\\p{N}]+")

/** [text] as it's compared in search: lowercase, without accents. */
fun searchKey(text: String): String = Marks.replace(Normalizer.normalize(text, Normalizer.Form.NFD), "").lowercase()

/** A name as it's said: no case, accents or punctuation, and no leading "the". */
fun spokenKey(name: String): String = NotWords.replace(searchKey(name), " ").trim().removePrefix("the ")
