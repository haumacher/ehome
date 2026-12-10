/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import java.util.LinkedHashSet;
import java.util.Set;

import com.top_logic.basic.Logger;
import com.top_logic.dob.ex.NoSuchAttributeException;
import com.top_logic.element.meta.MetaElementUtil;
import com.top_logic.knowledge.objects.KnowledgeItem;
import com.top_logic.knowledge.service.migration.StartupAction;
import com.top_logic.model.TLClass;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.model.util.TLModelUtil;

import de.haumacher.ehome.model.runtime.RuleTimeline;
import de.haumacher.ehome.model.runtime.TimelinePlan;

/**
 * The second step of the migration <code>Issue_251_Plan_weekdays</code> (haumacher/ehome #251): every
 * day plan gets its weekdays from the assignments the timeline had, which the migration's SQL kept as
 * flex attributes of the plan: {@value #PREFIX}<code>&lt;weekday&gt;</code> for each day an assignment
 * with days gave it, {@value #DEFAULT} for the plan of the default assignment, which gets every weekday
 * no other assignment of the timeline names. A day two assignments named stays with the first plan of
 * the timeline. The flex attributes are removed.
 *
 * <p>
 * Runs once, in the started application after the migration, in a transaction of the migration
 * service.
 * </p>
 */
public class TimelineDaysMigration implements StartupAction {

	/** The prefix of the flex attributes the migration's SQL kept the days of an assignment in. */
	public static final String PREFIX = "issue251.";

	/** The flex attribute marking the plan of the default assignment. */
	public static final String DEFAULT = PREFIX + "default";

	@Override
	public void perform() {
		int count = 0;
		TLClass type = (TLClass) TLModelUtil.findType("ehome.runtime:RuleTimeline");
		for (TLObject timeline : MetaElementUtil.getAllDirectInstancesOf(type, TLObject.class)) {
			count += migrate((RuleTimeline) timeline);
		}
		Logger.info("Weekdays of the day plans (haumacher/ehome #251): " + count + " plans with days.",
			TimelineDaysMigration.class);
	}

	/**
	 * Gives the plans of the timeline their days from the kept assignments; the caller provides the
	 * transaction.
	 *
	 * @return The number of plans given days.
	 */
	public static int migrate(RuleTimeline timeline) {
		int result = 0;
		Set<TLClassifier> named = new LinkedHashSet<>();
		TimelinePlan defaultPlan = null;
		for (TLObject obj : RuleExport.objects(timeline.getPlans())) {
			TimelinePlan plan = (TimelinePlan) obj;
			Set<TLClassifier> days = new LinkedHashSet<>();
			for (TLClassifier day : PlanDays.weekdays()) {
				if (take(plan, PREFIX + day.getName()) && named.add(day)) {
					days.add(day);
				}
			}
			if (take(plan, DEFAULT) && defaultPlan == null) {
				defaultPlan = plan;
			}
			if (!days.isEmpty()) {
				plan.setDays(days);
				result++;
			}
		}
		if (defaultPlan != null) {
			Set<TLClassifier> days = new LinkedHashSet<>(defaultPlan.getDays());
			boolean had = !days.isEmpty();
			for (TLClassifier day : PlanDays.weekdays()) {
				if (!named.contains(day)) {
					days.add(day);
				}
			}
			defaultPlan.setDays(days);
			if (!had && !days.isEmpty()) {
				result++;
			}
		}
		return result;
	}

	/**
	 * Whether the plan has the given flex attribute; it is removed.
	 */
	private static boolean take(TLObject plan, String attribute) {
		KnowledgeItem item = plan.tHandle();
		Object value;
		try {
			value = item.getAttributeValue(attribute);
		} catch (NoSuchAttributeException ex) {
			return false;
		}
		if (value == null) {
			return false;
		}
		item.setAttributeValue(attribute, null);
		return true;
	}

}
