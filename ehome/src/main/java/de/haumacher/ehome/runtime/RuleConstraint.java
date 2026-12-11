/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.col.Sink;
import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.Name;
import com.top_logic.basic.config.annotation.TagName;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;
import com.top_logic.model.form.OverlayLookup;
import com.top_logic.model.util.Pointer;

/**
 * {@link ConstraintCheck} of a field of a rule or schedule entry (haumacher/ehome #57): the field is
 * refused as the controller would refuse it ({@link RuleExport#fieldProblem(Object, String, Object, boolean)}).
 *
 * <p>
 * With {@link Config#isSyntax()} it checks that the text is an expression or literal of the rule
 * language, an error (a text that does not parse is not stored); without, it reports the refusal of
 * the controller's loader as a warning (a rule may be saved half-done). The check depends on every
 * field of the object it belongs to (a value is checked against the datapoint of its action), so a
 * form checks a field again when another field of the object changes.
 * </p>
 *
 * <p>
 * The output of a schedule entry that the loader accepts is also refused when it is a writable
 * application datapoint ({@link ApplicationDatapoints#outputProblem(Object, Object)}): the controller
 * refuses commands to it.
 * </p>
 */
public class RuleConstraint extends AbstractConfiguredInstance<RuleConstraint.Config<?>> implements ConstraintCheck {

	/**
	 * Configuration of {@link RuleConstraint}.
	 */
	@TagName("rule-constraint")
	public interface Config<I extends RuleConstraint> extends PolymorphicConfiguration<I> {

		/**
		 * Whether the check is the one of the syntax (an error) instead of the controller's
		 * refusals (a warning).
		 */
		@Name("syntax")
		boolean isSyntax();
	}

	/**
	 * Creates a {@link RuleConstraint} from configuration.
	 */
	@CalledByReflection
	public RuleConstraint(InstantiationContext context, Config<?> config) {
		super(context, config);
	}

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		boolean syntax = getConfig().isSyntax();
		if (!syntax && "identifier".equals(attribute.getName()) && "RuleParameter".equals(object.tType().getName())
			&& RuleExport.parameterIdProblem(object.tValue(attribute), object) != null) {
			// Reported as the error of the input (haumacher/ehome #110), not again as a warning.
			return null;
		}
		if (!syntax && attribute.getName().equals(LabelLimit.attribute(object))
			&& LabelLimit.problem(object.tValue(attribute), object) != null) {
			// Reported as the error of the input (haumacher/ehome #116), not again as a warning.
			return null;
		}
		if (DecisionTables.TYPES.contains(object.tType().getName())) {
			// A part of a decision table (haumacher/ehome #249): its cells are no texts of the rule language.
			return DecisionTables.fieldProblem(object, attribute.getName(), object.tValue(attribute), syntax);
		}
		ResKey problem = RuleExport.fieldProblem(object, attribute.getName(), object.tValue(attribute), syntax);
		if (problem == null && !syntax && "output".equals(attribute.getName())) {
			// Accepted by the loader, but commands to the output would be refused.
			return ApplicationDatapoints.outputProblem(object, object.tValue(attribute));
		}
		return problem;
	}

	@Override
	public void traceDependencies(TLObject object, TLStructuredTypePart attribute, Sink<Pointer> trace,
			OverlayLookup overlays) {
		for (TLStructuredTypePart part : object.tType().getAllParts()) {
			if (part != attribute) {
				trace.add(Pointer.create(object, part));
			}
		}
	}

	@Override
	public ConstraintType type() {
		return getConfig().isSyntax() ? ConstraintType.ERROR : ConstraintType.WARNING;
	}

}
