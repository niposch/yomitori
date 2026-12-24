/*
 * Port of Yomitan's ext/js/language/language-transformer.js
 * Copyright (C) 2024-2026 Yomitan Authors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */
package de.niposch.yomitori.japanese

import org.json.JSONArray
import org.json.JSONObject

/**
 * Undoes inflections breadth-first with Yomitan's rules (see scripts/update-yomitan-transforms.mjs,
 * and update-yomitan-languages.mjs for the languages other than Japanese).
 * Every result carries condition flags: which word types (v1, v5, adj-i, ...) or intermediate
 * forms (-て, -ます, ...) it can be. A dictionary entry fits a result if its part-of-speech rules
 * share a flag with it ([conditionsMatch]).
 */
class LanguageTransformer(descriptorJson: String) {

    class Transform(val id: String, val name: String, val description: String, val rules: List<Rule>)

    /**
     * A rule takes [text][matches] back a step: an ending ([Kind.SUFFIX]), a beginning or a whole
     * word replaced, or what a regular expression says ([Kind.REGEX]: [inflected] is found in it,
     * and each of [replacements] made in turn).
     */
    class Rule(
        private val kind: Kind,
        private val inflected: String,
        private val deinflected: String,
        val conditionsIn: Int,
        val conditionsOut: Int,
        private val replacements: List<Replacement> = emptyList(),
    ) {
        enum class Kind { SUFFIX, PREFIX, WHOLE_WORD, REGEX }

        class Replacement(val pattern: Regex, val by: String, val all: Boolean)

        private val regex by lazy { Regex(inflected) }

        /** The only character a text it matches can end in; null if there are several */
        internal val last: Char? = when (kind) {
            Kind.SUFFIX, Kind.WHOLE_WORD -> inflected.last()
            Kind.PREFIX -> null
            Kind.REGEX -> inflected.takeIf { it.endsWith('$') && '|' !in it && it.length > 2 }?.let { it[it.length - 2] }
                ?.takeIf { it.isLetter() && inflected.getOrNull(inflected.length - 3) != '\\' }
        }

        fun matches(text: String) = when (kind) {
            Kind.SUFFIX -> text.endsWith(inflected)
            Kind.PREFIX -> text.startsWith(inflected)
            Kind.WHOLE_WORD -> text == inflected
            Kind.REGEX -> regex.containsMatchIn(text)
        }

        fun deinflect(text: String) = when (kind) {
            Kind.SUFFIX -> text.dropLast(inflected.length) + deinflected
            Kind.PREFIX -> deinflected + text.drop(inflected.length)
            Kind.WHOLE_WORD -> deinflected
            Kind.REGEX -> replacements.fold(text) { t, r -> if (r.all) r.pattern.replace(t, r.by) else r.pattern.replaceFirst(t, r.by) }
        }
    }

    private class Place(val transform: Transform, val index: Int, val rule: Rule)

    /** One rule application; [text] is the form the rule was applied to. */
    data class TraceFrame(val transform: String, val ruleIndex: Int, val text: String)

    /** [trace] lists the applied rules, the one nearest the dictionary form first. */
    data class TransformedText(val text: String, val conditions: Int, val trace: List<TraceFrame>)

    val transforms: List<Transform>
    private val conditionFlags: Map<String, Int>
    private val partOfSpeechFlags: Map<String, Int>

    init {
        val descriptor = JSONObject(descriptorJson)
        val conditions = descriptor.getJSONArray("conditions").objects()
        conditionFlags = conditionFlagsMap(conditions)
        partOfSpeechFlags = conditions
            .filter { it.getBoolean("isDictionaryForm") }
            .associate { it.getString("name") to conditionFlags.getValue(it.getString("name")) }
        transforms = descriptor.getJSONArray("transforms").objects().map { transform ->
            val id = transform.getString("id")
            Transform(
                id = id,
                name = transform.getString("name"),
                description = transform.optString("description"),
                rules = transform.getJSONArray("rules").objects().mapIndexed { j, rule ->
                    Rule(
                        kind = when (val type = rule.getString("type")) {
                            "suffix" -> Rule.Kind.SUFFIX
                            "prefix" -> Rule.Kind.PREFIX
                            "wholeWord" -> Rule.Kind.WHOLE_WORD
                            "regex" -> Rule.Kind.REGEX
                            else -> throw IllegalArgumentException("Unknown rule type $type")
                        },
                        inflected = rule.getString("inflected"),
                        deinflected = rule.getString("deinflected"),
                        conditionsIn = strictFlags(rule.getJSONArray("conditionsIn").strings())
                            ?: throw IllegalArgumentException("Invalid conditionsIn for transform $id.rules[$j]"),
                        conditionsOut = strictFlags(rule.getJSONArray("conditionsOut").strings())
                            ?: throw IllegalArgumentException("Invalid conditionsOut for transform $id.rules[$j]"),
                        replacements = rule.optJSONArray("replace")?.let { list ->
                            List(list.length()) { list.getJSONArray(it) }.map { r -> Rule.Replacement(Regex(r.getString(0)), r.getString(1), r.optString(2) == "all") }
                        }.orEmpty(),
                    )
                },
            )
        }
    }

    /**
     * All rules in their order, and those that a text ending in a character can match, made the
     * first time one does: some languages have thousands, few of them for any one ending.
     */
    private val places = transforms.flatMap { t -> t.rules.mapIndexed { j, rule -> Place(t, j, rule) } }
    private val byLast = java.util.concurrent.ConcurrentHashMap<Char, List<Place>>()

    private fun rulesFor(text: String): List<Place> {
        val last = text.lastOrNull() ?: return emptyList()
        return byLast.getOrPut(last) { places.filter { it.rule.last == null || it.rule.last == last } }
    }

    fun transform(sourceText: String): List<TransformedText> {
        val results = mutableListOf(TransformedText(sourceText, 0, emptyList()))
        var i = 0
        while (i < results.size) {
            val (text, conditions, trace) = results[i++]
            for (place in rulesFor(text)) {
                val rule = place.rule
                if (!conditionsMatch(conditions, rule.conditionsIn) || !rule.matches(text)) continue
                if (trace.any { it.transform == place.transform.id && it.ruleIndex == place.index && it.text == text }) continue // cycle
                results += TransformedText(
                    rule.deinflect(text),
                    rule.conditionsOut,
                    listOf(TraceFrame(place.transform.id, place.index, text)) + trace,
                )
            }
        }
        return results
    }

    /** Flags of a dictionary entry's part-of-speech rules; unknown ones count for nothing. */
    fun conditionFlagsFromPartsOfSpeech(partsOfSpeech: List<String>): Int =
        partsOfSpeech.fold(0) { flags, pos -> flags or (partOfSpeechFlags[pos] ?: 0) }

    fun conditionFlagsFromConditionType(conditionType: String): Int = conditionFlags[conditionType] ?: 0

    /** Flags of every dictionary form (v1, v5, adj-i, ...): a result with one of them can be a word as listed. */
    val dictionaryFormFlags: Int get() = partOfSpeechFlags.values.fold(0) { flags, flag -> flags or flag }

    /** Conditions without sub-conditions get one bit each; the others combine their sub-conditions' bits. */
    private fun conditionFlagsMap(conditions: List<JSONObject>): Map<String, Int> {
        val flags = HashMap<String, Int>()
        var nextFlagIndex = 0
        var targets = conditions
        while (targets.isNotEmpty()) {
            val nextTargets = mutableListOf<JSONObject>()
            for (condition in targets) {
                val subConditions = condition.optJSONArray("subConditions")
                if (subConditions == null) {
                    require(nextFlagIndex < 32) { "Maximum number of conditions was exceeded" }
                    flags[condition.getString("name")] = 1 shl nextFlagIndex++
                } else {
                    val multiFlags = strictFlags(subConditions.strings(), flags)
                    if (multiFlags == null) nextTargets += condition else flags[condition.getString("name")] = multiFlags
                }
            }
            require(nextTargets.size < targets.size) { "Cycle in subConditions" }
            targets = nextTargets
        }
        return flags
    }

    private fun strictFlags(conditionTypes: List<String>, flags: Map<String, Int> = conditionFlags): Int? {
        var result = 0
        for (type in conditionTypes) result = result or (flags[type] ?: return null)
        return result
    }

    companion object {
        /** A result with no conditions (the text as written) fits anything; otherwise they must share a flag. */
        fun conditionsMatch(currentConditions: Int, nextConditions: Int): Boolean =
            currentConditions == 0 || (currentConditions and nextConditions) != 0

        private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

        private fun JSONArray.strings() = List(length()) { getString(it) }
    }
}
