/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.modules;

import static test.de.haumacher.ehome.importer.TestEtsImport.importSample;
import static test.de.haumacher.ehome.importer.TestEtsImport.withoutMasterData;

import java.util.List;
import java.util.Locale;

import com.top_logic.basic.logging.Level;
import com.top_logic.basic.util.ResourcesModule;

/**
 * The import of the artificial product files of the module tests (haumacher/ehome #119, made by
 * <code>src/test/fixtures/make-fixtures.py</code>) into the database shared by the tests.
 */
final class ModuleFixtures {

	private ModuleFixtures() {
		// Static only.
	}

	/**
	 * Imports the product file of the given name.
	 *
	 * @return The texts of the errors and warnings of the import, but those about the mask versions of
	 *         its master data, which depend on what other tests imported before (see
	 *         <code>TestEtsImport.withoutMasterData</code>).
	 */
	static List<String> importProduct(String file) throws Exception {
		return withoutMasterData(importSample(file)).stream()
			.filter(m -> m.getLevel() == Level.ERROR || m.getLevel() == Level.WARN)
			.map(m -> ResourcesModule.getInstance().getBundle(Locale.ENGLISH).getString(m.getMessage())).toList();
	}

}
