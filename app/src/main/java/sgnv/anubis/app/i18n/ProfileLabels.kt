package sgnv.anubis.app.i18n

import sgnv.anubis.app.R
import sgnv.anubis.app.data.model.AndroidProfile

object ProfileLabels {
    fun state(state: sgnv.anubis.app.data.model.ProfileState): String = AppText.get(when (state) {
        sgnv.anubis.app.data.model.ProfileState.ACTIVE -> R.string.profile_state_active
        sgnv.anubis.app.data.model.ProfileState.LOCKED -> R.string.profile_state_locked
        sgnv.anubis.app.data.model.ProfileState.PAUSED -> R.string.profile_state_paused
        sgnv.anubis.app.data.model.ProfileState.UNAVAILABLE -> R.string.profile_state_unavailable
    })
    internal fun shortcutNames(profiles: List<AndroidProfile>, ownId: Int) =
        shortcutNames(profiles.associate { profile ->
            profile.userId to label(profile, ownId).ifBlank { profile.userId.toString() }
        })

    internal fun shortcutNames(names: Map<Int, String>): Map<Int, String> {
        val counts = names.values.groupingBy { it }.eachCount()
        return names.mapValues { (id, name) -> if (counts[name] == 1) name else "$name · $id" }
    }

    fun label(profile: AndroidProfile, ownId: Int): String = when {
        profile.userId == ownId -> AppText.get(R.string.profile_main)
        profile.type.contains("MANAGED") -> AppText.get(R.string.profile_work)
        else -> profile.name
    }
}
