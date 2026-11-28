package sgnv.anubis.app.policy

import sgnv.anubis.app.data.model.AppGroup

/** Resuming a whole profile makes every available app runnable together. */
object ProfilePolicyRules {
    fun isCompatible(groups: Collection<AppGroup>): Boolean = groups.all { it == AppGroup.LOCAL }
}
