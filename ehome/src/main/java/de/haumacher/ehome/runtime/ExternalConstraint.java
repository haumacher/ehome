/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import com.top_logic.basic.CalledByReflection;
import com.top_logic.basic.col.Sink;
import com.top_logic.basic.config.AbstractConfiguredInstance;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.config.PolymorphicConfiguration;
import com.top_logic.basic.config.annotation.TagName;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLStructuredTypePart;
import com.top_logic.model.annotate.util.ConstraintCheck;
import com.top_logic.model.form.OverlayLookup;
import com.top_logic.model.util.Pointer;

/**
 * {@link ConstraintCheck} of a field of an external source or of its binding (haumacher/ehome #252):
 * the field is refused as the controller would refuse it
 * ({@link ExternalSources#problem(TLObject, String, Object)}), as a warning: a source may be saved
 * half-done, the image refuses it. The check depends on every field of the object (the datapoint of a
 * binding on its weather variable), so a form checks a field again when another one changes.
 */
public class ExternalConstraint extends AbstractConfiguredInstance<ExternalConstraint.Config<?>>
		implements ConstraintCheck {

	/**
	 * Configuration of {@link ExternalConstraint}.
	 */
	@TagName("external-constraint")
	public interface Config<I extends ExternalConstraint> extends PolymorphicConfiguration<I> {
		// No properties.
	}

	/**
	 * Creates a {@link ExternalConstraint} from configuration.
	 */
	@CalledByReflection
	public ExternalConstraint(InstantiationContext context, Config<?> config) {
		super(context, config);
	}

	@Override
	public ResKey check(TLObject object, TLStructuredTypePart attribute) {
		return ExternalSources.problem(object, attribute.getName(), object.tValue(attribute));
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
		return ConstraintType.WARNING;
	}

}
