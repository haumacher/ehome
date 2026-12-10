/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package de.haumacher.ehome.runtime;

import java.util.List;

import com.top_logic.basic.config.ConfigurationException;
import com.top_logic.basic.config.InstantiationContext;
import com.top_logic.basic.util.ResKey;
import com.top_logic.model.TLObject;
import com.top_logic.model.TLType;
import com.top_logic.model.search.expr.EvalContext;
import com.top_logic.model.search.expr.GenericMethod;
import com.top_logic.model.search.expr.SearchExpression;
import com.top_logic.model.search.expr.config.dom.Expr;
import com.top_logic.model.search.expr.config.operations.AbstractSimpleMethodBuilder;
import com.top_logic.util.Resources;

/**
 * TL-Script functions of the open points of a project and their fixes (haumacher/ehome #247,
 * {@link OpenPoints}): the tab "Open points" of the project and the points of a rule in the rule
 * tab show them in one table, the dialog "Fix" applies the fix the user chooses to the selected
 * points.
 */
public class OpenPointFunctions extends GenericMethod {

	/**
	 * The functions.
	 */
	public enum Function {
		/**
		 * <code>openPoints(project)</code>: the open points of the project as rows of a table
		 * ({@link OpenPoints#rows(List)}).
		 */
		openPoints(1, true),
		/**
		 * <code>openPointsOf(object)</code>: the open points about the object or its parts (the
		 * points of a rule) as rows of a table.
		 */
		openPointsOf(1, true),
		/**
		 * <code>openPointCount(project)</code>: the number of the open points of the project.
		 */
		openPointCount(1, true),
		/**
		 * <code>openPointChoices(points)</code>: what the user chooses from to fix the selected
		 * points ({@link OpenPoints#choices(java.util.Collection)}).
		 */
		openPointChoices(1, true),
		/**
		 * <code>openPointApply(points, choice)</code>: applies the chosen fix to the selected points;
		 * what was left alone, for the user, or nothing ({@link OpenPoints#apply(java.util.Collection,
		 * Object)}); must run in a transaction.
		 */
		openPointApply(2, false),
		/**
		 * <code>datapointName(datapoint)</code>: the display text of a datapoint, <code>Name (id)</code>
		 * ({@link DatapointNames#name(TLObject)}, haumacher/ehome #250).
		 */
		datapointName(1, true);

		private final int _arity;

		private final boolean _sideEffectFree;

		Function(int arity, boolean sideEffectFree) {
			_arity = arity;
			_sideEffectFree = sideEffectFree;
		}
	}

	private final Function _function;

	/**
	 * Creates a {@link OpenPointFunctions}.
	 */
	protected OpenPointFunctions(String name, Function function, SearchExpression[] arguments) {
		super(name, arguments);
		_function = function;
	}

	@Override
	public GenericMethod copy(SearchExpression[] arguments) {
		return new OpenPointFunctions(getName(), _function, arguments);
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
		return _function._sideEffectFree;
	}

	@Override
	public boolean canEvaluateAtCompileTime(Object[] arguments) {
		return false;
	}

	@Override
	protected Object eval(Object[] arguments, EvalContext definitions) {
		switch (_function) {
			case openPoints:
				return arguments[0] instanceof TLObject project
					? OpenPoints.rows(OpenPoints.points(project)) : List.of();
			case openPointsOf:
				return arguments[0] instanceof TLObject obj ? OpenPoints.rows(OpenPoints.pointsOf(obj)) : List.of();
			case openPointCount:
				return SearchExpression.toNumber(
					arguments[0] instanceof TLObject project ? OpenPoints.points(project).size() : 0);
			case openPointChoices:
				return OpenPoints.choices(OpenPoints.points(arguments[0]));
			case openPointApply: {
				ResKey left = OpenPoints.apply(OpenPoints.points(arguments[0]), arguments[1]);
				return left == null ? null : Resources.getInstance().getString(left);
			}
			case datapointName:
				return arguments[0] instanceof TLObject datapoint ? DatapointNames.name(datapoint) : null;
			default:
				return null;
		}
	}

	/**
	 * Builder for {@link OpenPointFunctions}.
	 */
	public static final class Builder extends AbstractSimpleMethodBuilder<OpenPointFunctions> {

		private final Function _function;

		/**
		 * Creates a {@link Builder}.
		 */
		public Builder(InstantiationContext context, Config<?> config) {
			super(context, config);
			_function = Function.valueOf(config.getName());
		}

		@Override
		public OpenPointFunctions build(Expr expr, SearchExpression[] args) throws ConfigurationException {
			checkArgs(expr, args, _function._arity, _function._arity);
			return new OpenPointFunctions(getConfig().getName(), _function, args);
		}

		@Override
		public Object getId() {
			return _function;
		}
	}

}
