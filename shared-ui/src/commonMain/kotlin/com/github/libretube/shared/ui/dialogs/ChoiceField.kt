package com.github.libretube.shared.ui.dialogs

/** A choice of one of [options], of which [selected] is chosen at first. */
class ChoiceField(val label: String, val options: List<String>, val selected: Int = 0)
