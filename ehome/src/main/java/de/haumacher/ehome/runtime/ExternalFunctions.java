/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import java.util.List;

import com.top_logic.basic.config.ConfigurationException;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLType;
import com.top_logic.model.search.expr.EvalContext;
import com.top_logic.model.search.expr.GenericMethod;
import com.top_logic.model.search.expr.SearchExpression;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.config.operations.AbstractSimpleMethodBuilder;

/**
 * The TL-Script functions of the external sources of a project (haumacher/ehome #252,
 * {@link ExternalSources}), each registered in <code>ehome.runtime.config.xml</code> under the name of
 * its {@link Function} constant with the {@link Builder} of this class. None has a side effect.
 */
public class ExternalFunctions extends GenericMethod {

	/**
	 * The functions.
	 */
	public enum Function {
		/**
		 * <code>externalDatapointOptions(binding)</code>: the application datapoints a binding may feed
		 * ({@link ExternalSources#datapointOptions(TLObject)}).
		 */
		externalDatapointOptions,
		/**
		 * <code>externalKind(binding)</code>: the kind of the source of a binding
		 * (<code>ehome.runtime:ExternalSourceKind</code>), <code>null</code> for none.
		 */
		externalKind,
		/**
		 * <code>externalBinding(datapoint)</code>: what feeds the application datapoint, for the user
		 * (<code>External source weather: cloud_cover</code>), <code>null</code> for nothing.
		 */
		externalBinding;
	}

	private final Function _function;

	/**
	 * Creates a {@link ExternalFunctions}.
	 */
	protected ExternalFunctions(String name, Function function, SearchExpression[] arguments) {
		super(name, arguments);
		_function = function;
	}

	@Override
	public GenericMethod copy(SearchExpression[] arguments) {
		return new ExternalFunctions(getName(), _function, arguments);
	}

	@Override
	public Object getId() {
		return _function;
	}

	@Override
	public TLType getType(List<TLType> argumentTypes) {
		return null;
	}

	@Override
	public boolean isSideEffectFree() {
		return true;
	}

	@Override
	public boolean canEvaluateAtCompileTime(Object[] arguments) {
		return false;
	}

	@Override
	protected Object eval(Object[] arguments, EvalContext definitions) {
		if (!(arguments[0] instanceof TLObject obj)) {
			return _function == Function.externalDatapointOptions ? List.of() : null;
		}
		switch (_function) {
			case externalDatapointOptions:
				return ExternalSources.datapointOptions(obj);
			case externalKind:
				return ExternalSources.kind(obj);
			case externalBinding: {
				TLObject binding = ExternalSources.bindingOf(obj);
				return binding == null ? null : ExternalSources.describe(binding);
			}
			default:
				return null;
		}
	}

	/**
	 * Builder for {@link ExternalFunctions}.
	 */
	public static final class Builder extends AbstractSimpleMethodBuilder<ExternalFunctions> {

		private final Function _function;

		/**
		 * Creates a {@link Builder}.
		 */
		public Builder(InstantiationContext context, Config<?> config) {
			super(context, config);
			_function = Function.valueOf(config.getName());
		}

		@Override
		public ExternalFunctions build(Expr expr, SearchExpression[] args) throws ConfigurationException {
			checkArgs(expr, args, 1, 1);
			return new ExternalFunctions(getConfig().getName(), _function, args);
		}

		@Override
		public Object getId() {
			return _function;
		}
	}

}
