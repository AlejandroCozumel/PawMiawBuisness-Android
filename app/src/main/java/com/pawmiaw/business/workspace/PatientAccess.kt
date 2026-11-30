package com.pawmiaw.business

//
//  What a screen offers someone by whose patients they see (docs/patient-access.md in PawMiawIos).
//  The server decides whose history opens; these only keep a screen from offering what it would
//  refuse. No screen in here: tested.
//

object PatientAccessRules {
    const val careRole = "care_staff"
    /** A 403 that says it all: its own sentence is shown, never a screen's general one. */
    const val readOnlyCode = "patient_read_only"

    /**
     * The care role as it comes (groomers, walkers, sitters): only the pets given to them, so no
     * records and nobody else's visits, stays or hospital. Only a server with the rule has the role.
     */
    fun onlyOwnCare(role: String?, permissions: Collection<String>): Boolean =
        role == careRole && listOf(Permission.recordsView, Permission.appointmentsAssignAnyone, Permission.staysView, Permission.hospitalView)
            .none { it.rawValue in permissions }

    /**
     * Whether a client's name elsewhere (a visit, a stay) leads to the client's page. The care
     * role's visits are mostly of other people's clients; a client of theirs opens from its pet's chart.
     */
    fun linksToClients(role: String?, permissions: Collection<String>): Boolean {
        fun has(permission: Permission) = permission.rawValue in permissions
        if (!has(Permission.clientsView)) return false
        return has(Permission.clientsAssignAnyone) || (has(Permission.clientsAssignSelf) && !onlyOwnCare(role, permissions))
    }

    /** Whether a visit's pet leads to its chart. One nobody has taken shows the care role its care card, not its chart. */
    fun opensChart(role: String?, permissions: Collection<String>, taken: Boolean): Boolean =
        Permission.clientsView.rawValue in permissions && (taken || !onlyOwnCare(role, permissions))

    /**
     * Whether a count of clients says the business has none ("Add your first client and pet", in
     * place of a page). Someone who only sees their own may have none and still have visits,
     * patients and records. So may a count `narrowed` to one person. Null: not known.
     */
    fun businessHasNoClients(count: Int?, permissions: Collection<String>, narrowed: Boolean = false): Boolean =
        count == 0 && !narrowed && Permission.clientsView.rawValue in permissions && Permission.clientsAssignAnyone.rawValue in permissions
}

val Workspace.onlyOwnCare: Boolean
    get() = PatientAccessRules.onlyOwnCare(current?.role, current?.effectivePermissions ?: emptyList())

val Workspace.linksToClients: Boolean
    get() = PatientAccessRules.linksToClients(current?.role, current?.effectivePermissions ?: emptyList())

fun Workspace.opensChart(taken: Boolean): Boolean =
    PatientAccessRules.opensChart(current?.role, current?.effectivePermissions ?: emptyList(), taken)

fun Workspace.businessHasNoClients(count: Int?, narrowed: Boolean = false): Boolean =
    PatientAccessRules.businessHasNoClients(count, current?.effectivePermissions ?: emptyList(), narrowed)
