package com.intland.codebeamer.event.impl;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.intland.codebeamer.event.BaseEvent;
import com.intland.codebeamer.event.util.VetoException;
import com.intland.codebeamer.manager.TrackerItemManager;
import com.intland.codebeamer.manager.util.ActionData;
import com.intland.codebeamer.manager.workflow.ActionCall;
import com.intland.codebeamer.manager.workflow.ActionParam;
import com.intland.codebeamer.manager.workflow.ActionParam.Field;
import com.intland.codebeamer.manager.workflow.ActionParam.Type;
import com.intland.codebeamer.manager.workflow.ActionPredicate;
import com.intland.codebeamer.manager.workflow.WorkflowAction;
import com.intland.codebeamer.manager.workflow.WorkflowPhase;
import com.intland.codebeamer.persistence.dao.TrackerItemDao;
import com.intland.codebeamer.persistence.dto.ArtifactDto;
import com.intland.codebeamer.persistence.dto.DownstreamTrackerItemWrapper;
import com.intland.codebeamer.persistence.dto.TimeFilter;
import com.intland.codebeamer.persistence.dto.TrackerDto;
import com.intland.codebeamer.persistence.dto.TrackerItemDto;
import com.intland.codebeamer.persistence.dto.TrackerLayoutLabelDto;
import com.intland.codebeamer.persistence.dto.UserDto;
import com.intland.codebeamer.persistence.dto.WorkflowActionDto;
import com.intland.codebeamer.persistence.dto.base.NamedDto;
import com.intland.codebeamer.remoting.GroupType;

/**
 * DEBUG VERSION — includes verbose log.warn statements for troubleshooting.
 * Use this version when the guard is not behaving as expected.
 * Replace the production AntiCyclicReferenceGuard.java with this file and rebuild.
 *
 * NOTE: Change the @Component name to "AntiCyclicReferenceGuard" if deploying this
 * in place of the production version. Only one should be active at a time.
 */
@Component("AntiCyclicReferenceGuard_WithDebug")
@WorkflowAction(value = "Anti-Cyclic Reference Guard (Debug)", iconUrl = "/images/ClassHierarchy.gif")
public class AntiCyclicReferenceGuard_WithDebug {

	private static final Logger log = LogManager.getLogger(AntiCyclicReferenceGuard_WithDebug.class);

	@Autowired
	private TrackerItemManager trackerItemManager;

	@Autowired
	private TrackerItemDao trackerItemDao;

	@ActionPredicate
	public boolean isApplicable(TrackerDto tracker) {
		return true;
	}

	@ActionCall(WorkflowPhase.Before)
	public void checkForCyclicalReference(
			BaseEvent<ArtifactDto, TrackerItemDto, ActionData> event,
			WorkflowActionDto workflowActionDto,

			@ActionParam(
				value = "Upstream Reference Field",
				required = true,
				field = @Field(value = Type.reference, refType = GroupType.TRACKER_ITEM, multiple = false)
			)
			TrackerLayoutLabelDto upstreamField

	) throws VetoException {

		// Step 1 — Null guard + extract context
		UserDto user = event.getUser();
		TrackerItemDto itemA = event.getSecondarySource();

		if (itemA == null || upstreamField == null) {
			log.warn("[AntiCyclicGuard-DEBUG] null itemA or upstreamField — skipping");
			return;
		}

		Integer itemAId = itemA.getId();
		log.warn("[AntiCyclicGuard-DEBUG] === START === Item A ID: {}, upstreamField: {}", itemAId, upstreamField.getName());

		// Step 2 — Read proposed upstream IDs from the field being saved
		@SuppressWarnings("unchecked")
		List<? extends NamedDto> proposedUpstreamRefs =
				(List<? extends NamedDto>) upstreamField.getValue(itemA);

		if (proposedUpstreamRefs == null || proposedUpstreamRefs.isEmpty()) {
			log.warn("[AntiCyclicGuard-DEBUG] No proposed upstream refs found — skipping");
			return;
		}

		for (NamedDto proposed : proposedUpstreamRefs) {
			log.warn("[AntiCyclicGuard-DEBUG] Proposed upstream: ID={}, name={}, class={}",
					proposed != null ? proposed.getId() : "null",
					proposed != null ? proposed.getName() : "null",
					proposed != null ? proposed.getClass().getName() : "null");
		}

		// Step 3 — Fetch Item A's downstream items via TrackerItemDao
		Object downstreamResult = trackerItemDao.getDownstreamTrackerItems(
				user,                          // user — for permission checks
				itemA,                         // target — the item whose downstream refs we want
				null,                          // types — null = any tracker type
				null,                          // criteria — no additional filter
				TimeFilter.TF_NOFILTER,        // timeFilter — no time filter
				null,                          // page — null for default
				null,                          // sharedFieldNames — not needed
				null,                          // refFields — null = all reference fields
				null                           // trackerLayoutResolver — not needed
		);

		log.warn("[AntiCyclicGuard-DEBUG] downstreamResult type: {}, isNull: {}",
				downstreamResult != null ? downstreamResult.getClass().getName() : "null",
				downstreamResult == null);

		if (downstreamResult == null) {
			log.warn("[AntiCyclicGuard-DEBUG] downstreamResult is null — skipping");
			return;
		}

		// Step 4 — Extract downstream IDs via getList() using reflection
		Set<Integer> existingDownstreamIds = new HashSet<>();
		try {
			java.lang.reflect.Method getListMethod = downstreamResult.getClass().getMethod("getList");
			Object listObj = getListMethod.invoke(downstreamResult);
			log.warn("[AntiCyclicGuard-DEBUG] getList() returned type: {}", listObj != null ? listObj.getClass().getName() : "null");
			if (listObj instanceof List) {
				for (Object item : (List<?>) listObj) {
					log.warn("[AntiCyclicGuard-DEBUG] downstream item class: {}", item != null ? item.getClass().getName() : "null");
					if (item instanceof DownstreamTrackerItemWrapper) {
						Integer id = ((DownstreamTrackerItemWrapper) item).getId();
						log.warn("[AntiCyclicGuard-DEBUG] downstream item ID: {}", id);
						if (id != null) {
							existingDownstreamIds.add(id);
						}
					}
				}
			}
		} catch (Exception e) {
			log.warn("[AntiCyclicGuard-DEBUG] Failed to call getList(): {}", e.getMessage(), e);
		}

		log.warn("[AntiCyclicGuard-DEBUG] existingDownstreamIds: {}", existingDownstreamIds);

		if (existingDownstreamIds.isEmpty()) {
			log.warn("[AntiCyclicGuard-DEBUG] No downstream IDs found — skipping");
			return;
		}

		// Step 5 — For each proposed upstream ID, check against the downstream set
		for (NamedDto ref : proposedUpstreamRefs) {
			if (ref == null) {
				continue;
			}

			Integer proposedId = ref.getId();
			if (proposedId == null || proposedId.equals(itemAId)) {
				log.warn("[AntiCyclicGuard-DEBUG] Skipping proposedId={} (null or self-ref)", proposedId);
				continue;
			}

			log.warn("[AntiCyclicGuard-DEBUG] Checking proposedId={} against downstream set", proposedId);

			if (existingDownstreamIds.contains(proposedId)) {
				TrackerItemDto itemB = trackerItemManager.findById(user, proposedId);
				String itemBLabel = (itemB != null)
						? buildLabel(itemB)
						: "[ID:" + proposedId + "] (could not load)";

				log.warn("[AntiCyclicGuard-DEBUG] CYCLE DETECTED! Vetoing. proposedId={}, itemBLabel={}", proposedId, itemBLabel);
				throw new VetoException(buildVetoMessage(upstreamField.getName(), itemA, itemBLabel));
			}
		}

		log.warn("[AntiCyclicGuard-DEBUG] Check passed for item [{}]. Save allowed.", itemAId);
	}

	private String buildVetoMessage(String fieldName, TrackerItemDto itemA, String itemBLabel) {
		return "Cyclical Reference Blocked\n\n"
				+ "Field  : '" + fieldName + "'\n"
				+ "Item   : " + buildLabel(itemA) + "\n"
				+ "Problem: " + itemBLabel + " is already a DOWNSTREAM reference of "
				+ buildLabel(itemA) + ".\n"
				+ "         Adding it as an UPSTREAM creates a circular dependency.\n\n"
				+ "Fix    : Remove " + itemBLabel + " from the downstream references of "
				+ buildLabel(itemA) + " before establishing this upstream link.";
	}

	private String buildLabel(TrackerItemDto item) {
		String trackerName = item.getTracker() != null ? item.getTracker().getName() : "?";
		String itemName = item.getName() != null ? item.getName() : "(no name)";
		return "[" + trackerName + "][ID:" + item.getId() + "] " + itemName;
	}
}
