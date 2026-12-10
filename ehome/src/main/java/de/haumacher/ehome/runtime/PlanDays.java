/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.knowledge.objects.InvalidLinkException;
import com.top_logic.knowledge.objects.KnowledgeAssociation;
import com.top_logic.knowledge.objects.KnowledgeItem;
import com.top_logic.knowledge.objects.KnowledgeObject;
import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.knowledge.service.event.ModificationListener;
import com.top_logic.knowledge.service.event.PendingChanges;
import com.top_logic.model.TLClassifier;
import com.top_logic.model.TLObject;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.model.runtime.RuleTimeline;
import de.haumacher.ehome.model.runtime.TimelinePlan;

/**
 * A weekday belongs to at most one day plan of a timeline (haumacher/ehome #251, homecontrol
 * <code>spec/rules.md</code> 2.8): a day a plan gets is taken from the other plans of its timeline
 * that had it. A day no plan holds is a day without switching, the state of the day before holds
 * through it.
 *
 * <p>
 * A {@link ModificationListener} of the knowledge base: it sees every commit, whichever code gave a
 * plan a day (the plan's form, the create dialog, the assistant, an import), compares the days of
 * each plan that got a day with its days before the transaction and removes the added days from the
 * other plans of the timeline in the {@link Modification} it returns, which the knowledge base runs
 * within the commit. The days of a plan are links of their own: a changed set of days shows as a
 * created link, not as an update of the plan.
 * </p>
 *
 * <p>
 * Registered in <code>WEB-INF/autoconf/ehome.runtime.config.xml</code>.
 * </p>
 */
@ServiceDependencies({ PersistencyLayer.Module.class, ModelService.Module.class })
public class PlanDays extends ConfiguredManagedClass<PlanDays.Config<?>> implements ModificationListener {

	/**
	 * Configuration of {@link PlanDays}.
	 */
	public interface Config<I extends PlanDays> extends ConfiguredManagedClass.Config<I> {
		// No properties.
	}

	private KnowledgeBase _kb;

	/**
	 * Creates a {@link PlanDays} from configuration.
	 */
	public PlanDays(InstantiationContext context, Config<?> config) {
		super(context, config);
	}

	@Override
	protected void startUp() {
		super.startUp();
		_kb = PersistencyLayer.getKnowledgeBase();
		_kb.addModificationListener(this);
	}

	@Override
	protected void shutDown() {
		_kb.removeModificationListener(this);
		_kb = null;
		super.shutDown();
	}

	@Override
	public Modification createModification(KnowledgeBase kb, CommitActions actions, PendingChanges changes) {
		Set<TimelinePlan> touched = null;
		Set<TimelinePlan> created = new HashSet<>();
		for (KnowledgeItem item : changes.getCreated().values()) {
			TimelinePlan plan = null;
			if (item instanceof KnowledgeAssociation link) {
				plan = plan(source(link));
			} else if (item.getWrapper() instanceof TimelinePlan createdPlan) {
				plan = createdPlan;
				created.add(createdPlan);
			}
			if (plan != null && plan.tValid() && !plan.tTransient()) {
				if (touched == null) {
					touched = new LinkedHashSet<>();
				}
				touched.add(plan);
			}
		}
		if (touched == null) {
			return Modification.NONE;
		}
		Map<TimelinePlan, Set<TLClassifier>> added = new LinkedHashMap<>();
		for (TimelinePlan plan : touched) {
			Set<TLClassifier> days = new LinkedHashSet<>(plan.getDays());
			if (!created.contains(plan)) {
				days.removeAll(kb.withoutModifications(() -> Set.copyOf(plan.getDays())));
			}
			if (!days.isEmpty()) {
				added.put(plan, days);
			}
		}
		if (added.isEmpty()) {
			return Modification.NONE;
		}
		return () -> take(added);
	}

	@Override
	public Modification notifyUpcomingDeletion(KnowledgeBase kb, CommitActions actions, KnowledgeItem item) {
		return Modification.NONE;
	}

	/**
	 * Removes the days the given plans got from the other plans of their timelines; the caller
	 * provides the transaction. A day several of the plans got in one commit (only code changing
	 * several plans at once does so) belongs to the plan that got the fewest days, the most specific
	 * choice: a new timeline's first plan on every day gives way to a weekend plan created with it.
	 *
	 * @param added
	 *        The days each plan got, the plans in the order of their timelines.
	 */
	public static void take(Map<TimelinePlan, Set<TLClassifier>> added) {
		Map<TLObject, Map<TLClassifier, TimelinePlan>> owners = new LinkedHashMap<>();
		List<Map.Entry<TimelinePlan, Set<TLClassifier>>> bySize = new ArrayList<>(added.entrySet());
		bySize.sort(Comparator.comparingInt(entry -> entry.getValue().size()));
		for (Map.Entry<TimelinePlan, Set<TLClassifier>> entry : bySize) {
			TLObject timeline = entry.getKey().tContainer();
			if (timeline == null) {
				continue;
			}
			Map<TLClassifier, TimelinePlan> owner = owners.computeIfAbsent(timeline, x -> new HashMap<>());
			for (TLClassifier day : entry.getValue()) {
				owner.putIfAbsent(day, entry.getKey());
			}
		}
		for (Map.Entry<TLObject, Map<TLClassifier, TimelinePlan>> entry : owners.entrySet()) {
			if (!(entry.getKey() instanceof RuleTimeline timeline)) {
				continue;
			}
			Map<TLClassifier, TimelinePlan> owner = entry.getValue();
			for (TLObject obj : RuleExport.objects(timeline.getPlans())) {
				if (!(obj instanceof TimelinePlan plan)) {
					continue;
				}
				Set<TLClassifier> kept = new LinkedHashSet<>(plan.getDays());
				if (kept.removeIf(day -> owner.containsKey(day) && owner.get(day) != plan)) {
					plan.setDays(kept);
				}
			}
		}
	}

	/**
	 * The seven weekdays, Monday first, as a set that can be changed.
	 */
	public static Set<TLClassifier> weekdays() {
		Set<TLClassifier> result = new LinkedHashSet<>();
		for (int day = 1; day <= 7; day++) {
			result.add(RuleImport.classifier("Weekday", RuleExport.weekday(day)));
		}
		return result;
	}

	private static KnowledgeObject source(KnowledgeAssociation link) {
		try {
			return link.getSourceObject();
		} catch (InvalidLinkException ex) {
			return null;
		}
	}

	private static TimelinePlan plan(KnowledgeObject source) {
		return source != null && source.getWrapper() instanceof TimelinePlan plan ? plan : null;
	}

	/**
	 * Singleton reference for {@link PlanDays}.
	 */
	public static final class Module extends TypedRuntimeModule<PlanDays> {

		/** The singleton instance. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton constructor.
		}

		@Override
		public Class<PlanDays> getImplementation() {
			return PlanDays.class;
		}
	}

}
