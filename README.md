# Anti-Cyclic Reference Guard

A Codebeamer workflow action that prevents circular dependencies between tracker items by blocking saves that would create upstream/downstream reference cycles.

## Problem

When tracker items reference each other via upstream and downstream fields, it is possible to create circular dependencies:

```
Item A --upstream--> Item B --upstream--> Item A  (cycle!)
```

If Item B is already a **downstream** reference of Item A, adding Item B as an **upstream** reference of Item A creates an infinite loop that breaks traceability, reporting, and dependency graphs.

## How It Works

1. **Triggers before save** via `@ActionCall(WorkflowPhase.Before)` on the configured tracker
2. **Reads the upstream reference field** to get the proposed upstream item IDs
3. **Fetches Item A's existing downstream items** via `TrackerItemDao.getDownstreamTrackerItems()`
4. **Checks for overlap** - if any proposed upstream ID already exists in the downstream set, a cycle would be created
5. **Blocks the save** with a `VetoException` containing a descriptive error message

## Files

| File | Description |
|------|-------------|
| `AntiCyclicReferenceGuard.java` | Production version with minimal logging |
| `AntiCyclicReferenceGuard_WithDebug.java` | Debug version with verbose `log.warn` statements for troubleshooting |

## Configuration

1. Build the customization JAR and deploy it to your Codebeamer instance
2. In Codebeamer, navigate to the tracker where you want to prevent cycles
3. Open **Tracker Settings > Workflow > Actions**
4. Add the **"Anti-Cyclic Reference Guard"** workflow action
5. Configure the **Upstream Reference Field** parameter by selecting the reference field that represents upstream relationships (e.g., "Related Req 2", "Depends On", "Parent")

## Parameter

| Parameter | Type | Description |
|-----------|------|-------------|
| **Upstream Reference Field** | Dropdown (reference fields) | The reference field on the tracker that represents upstream relationships. The dropdown is auto-populated with all tracker item reference fields on the tracker. |

## Veto Message Example

When a cycle is detected, the user sees:

```
Cyclical Reference Blocked

Field  : 'Related Req 2'
Item   : [Requirement][ID:123] Requirement 123
Problem: [Requirement][ID:27921] Requirement 456 is already a DOWNSTREAM reference of [Requirement][ID:123] Requirement 123.
         Adding it as an UPSTREAM creates a circular dependency.

Fix    : Remove [Requirement][ID:27921] Requirement 456 from the downstream references of [Requirement][ID:123] Requirement 123 before establishing this upstream link.
```

## Dependencies

- Codebeamer (tested on CB 22.10+)
- Spring Framework (provided by Codebeamer)
- Log4j2 (provided by Codebeamer)

## Debugging

If the guard is not working as expected:

1. Replace `AntiCyclicReferenceGuard.java` with `AntiCyclicReferenceGuard_WithDebug.java`
2. Update the `@Component` name to `"AntiCyclicReferenceGuard"` in the debug file
3. Rebuild and redeploy
4. Check the application logs for entries prefixed with `[AntiCyclicGuard-DEBUG]`

Key log lines to look for:
- **"Proposed upstream"** - confirms which IDs are being added
- **"downstreamResult type"** - confirms the DAO returned data
- **"downstream item ID"** - shows each downstream item found
- **"existingDownstreamIds"** - the full set being checked against
- **"CYCLE DETECTED"** - confirms the veto path was triggered
