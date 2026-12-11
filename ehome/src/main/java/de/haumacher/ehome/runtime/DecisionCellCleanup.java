/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import java.util.ArrayList;
import java.util.List;

import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.module.ConfiguredManagedClass;
import com.top_logic.basic.module.ServiceDependencies;
import com.top_logic.basic.module.TypedRuntimeModule;
import com.top_logic.knowledge.objects.KnowledgeItem;
import com.top_logic.knowledge.service.CommitActions;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.event.Modification;
import com.top_logic.knowledge.service.event.ModificationListener;
import com.top_logic.knowledge.service.event.PendingChanges;
import com.top_logic.model.TLObject;
import com.top_logic.util.model.ModelService;

import de.haumacher.ehome.model.runtime.DecisionCondition;
import de.haumacher.ehome.model.runtime.DecisionInput;
import de.haumacher.ehome.model.runtime.DecisionOutput;
import de.haumacher.ehome.model.runtime.DecisionRow;
import de.haumacher.ehome.model.runtime.DecisionTable;
import de.haumacher.ehome.model.runtime.DecisionValue;

/**
 * A deleted input or output of a decision table (haumacher/ehome #249) takes its cells with it: the
 * condition cells of the input, the value cells of the output, in every row of its table.
 *
 * <p>
 * A {@link ModificationListener} of the knowledge base: whichever code deletes the column (the
 * table's view, the assistant, the model tools), the cells referring to it are deleted in the
 * {@link Modification} returned, within the same commit.
 * </p>
 *
 * <p>
 * Registered in <code>WEB-INF/autoconf/ehome.runtime.config.xml</code>.
 * </p>
 */
@ServiceDependencies({ PersistencyLayer.Module.class, ModelService.Module.class })
public class DecisionCellCleanup extends ConfiguredManagedClass<DecisionCellCleanup.Config<?>>
		implements ModificationListener {

	/**
	 * Configuration of {@link DecisionCellCleanup}.
	 */
	public interface Config<I extends DecisionCellCleanup> extends ConfiguredManagedClass.Config<I> {
		// No properties.
	}

	private KnowledgeBase _kb;

	/**
	 * Creates a {@link DecisionCellCleanup} from configuration.
	 */
	public DecisionCellCleanup(InstantiationContext context, Config<?> config) {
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
		return Modification.NONE;
	}

	@Override
	public Modification notifyUpcomingDeletion(KnowledgeBase kb, CommitActions actions, KnowledgeItem item) {
		if (!(item.getWrapper() instanceof TLObject column) || !(column instanceof DecisionInput || column instanceof DecisionOutput)
			|| !(column.tContainer() instanceof DecisionTable table)) {
			return Modification.NONE;
		}
		List<TLObject> cells = cells(table, column);
		if (cells.isEmpty()) {
			return Modification.NONE;
		}
		return () -> {
			for (TLObject cell : cells) {
				if (cell.tValid()) {
					cell.tDelete();
				}
			}
		};
	}

	/**
	 * The cells of the given input or output in the rows of the table.
	 */
	static List<TLObject> cells(DecisionTable table, TLObject column) {
		List<TLObject> result = new ArrayList<>();
		for (DecisionRow row : table.getRows()) {
			for (DecisionCondition cell : row.getConditions()) {
				if (cell.getInput() == column) {
					result.add(cell);
				}
			}
			for (DecisionValue cell : row.getValues()) {
				if (cell.getOutput() == column) {
					result.add(cell);
				}
			}
		}
		return result;
	}

	/**
	 * The module of {@link DecisionCellCleanup}.
	 */
	public static final class Module extends TypedRuntimeModule<DecisionCellCleanup> {

		/** The module. */
		public static final Module INSTANCE = new Module();

		private Module() {
			// Singleton.
		}

		@Override
		public Class<DecisionCellCleanup> getImplementation() {
			return DecisionCellCleanup.class;
		}
	}

}
