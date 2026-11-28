package sgnv.anubis.app.policy

import org.junit.Assert.*
import org.junit.Test
import sgnv.anubis.app.data.model.AppGroup

class ProfilePolicyRulesTest {
    @Test fun wholeProfileWithNoAppAssignmentsIsAllowed() = assertTrue(ProfilePolicyRules.isCompatible(emptyList()))
    @Test fun onlyLocalAppsAreCompatible() = assertTrue(ProfilePolicyRules.isCompatible(listOf(AppGroup.LOCAL)))
    @Test fun conflictingGroupsAreRejected() {
        AppGroup.entries.filter { it != AppGroup.LOCAL }.forEach {
            assertFalse(it.name, ProfilePolicyRules.isCompatible(listOf(AppGroup.LOCAL, it)))
        }
    }
}
