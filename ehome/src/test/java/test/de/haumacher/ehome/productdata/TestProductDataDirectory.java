/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.productdata;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.importer.TestEtsImport;

import com.top_logic.basic.i18n.log.BufferingI18NLog;
import com.top_logic.basic.logging.Level;
import com.top_logic.basic.util.ResKey;
import com.top_logic.basic.util.ResourcesModule;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.util.model.ModelService;
import com.top_logic.xio.importer.binding.ApplicationModelBinding;

import de.haumacher.ehome.importer.Importer;

/**
 * Imports every product file (<code>.knxprod</code>) of a directory outside the repository, for a
 * bulk check of the import against the databases of a manufacturer that cannot be committed.
 *
 * <p>
 * The directory is given by the system property {@value #DIRECTORY}; without it the test does
 * nothing. Each file is imported in a transaction of its own, the files in the order of their names;
 * a file whose import throws is rolled back and the next one is imported. The warnings and errors of
 * each file (but the messages about the master data, see {@link TestEtsImport#withoutMasterData(List)})
 * are listed per file in <code>target/product-data-directory.txt</code> and on the console. The test
 * fails if an import throws or reports an error; a warning is a finding of the report (a program
 * needing an ETS plug-in, a default value the program's own type does not allow), not a failure.
 * </p>
 *
 * <p>
 * The import adds the files' master data, manufacturers, catalogs and programs to the database the
 * tests of the module share, so run it alone:
 * </p>
 *
 * <pre>
 * ./mvnw test -DskipTests=false -pl ehome -Dtest=TestProductDataDirectory -Dehome.productDataDir=/path/to/dir
 * </pre>
 */
@SuppressWarnings("javadoc")
public class TestProductDataDirectory extends BasicTestCase {

	/** The system property naming the directory of the product files. */
	public static final String DIRECTORY = "ehome.productDataDir";

	private static final String REPORT = "target/product-data-directory.txt";

	public void testDirectory() throws Exception {
		String directory = System.getProperty(DIRECTORY);
		if (directory == null || directory.isBlank()) {
			// No directory given: nothing to check.
			return;
		}
		File[] files = new File(directory).listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".knxprod"));
		assertNotNull("Not a directory: " + directory, files);
		Arrays.sort(files);

		StringBuilder report = new StringBuilder();
		int failed = 0;
		int warned = 0;
		for (File file : files) {
			long start = System.nanoTime();
			List<String> findings = importFile(file);
			long millis = (System.nanoTime() - start) / 1_000_000;
			boolean failure = findings.stream().anyMatch(f -> !f.startsWith(Level.WARN.name()));
			report.append(failure ? "FAIL " : findings.isEmpty() ? "OK   " : "WARN ").append(file.getName())
				.append(" (").append(millis).append(" ms)\n");
			for (String finding : findings) {
				report.append("     ").append(finding.replace("\n", "\n     ")).append('\n');
			}
			if (failure) {
				failed++;
			} else if (!findings.isEmpty()) {
				warned++;
			}
		}
		report.insert(0, files.length + " product files in " + directory + ": " + failed + " failed, " + warned
			+ " with warnings\n\n");
		Files.writeString(new File(REPORT).toPath(), report, StandardCharsets.UTF_8);
		System.out.println(report);
		assertEquals(report.toString(), 0, failed);
	}

	/**
	 * Imports the given product file and returns its warnings and errors, or the exception the
	 * import threw.
	 */
	private static List<String> importFile(File file) {
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		Importer importer = new Importer(new ApplicationModelBinding(kb, ModelService.getApplicationModel(), false));
		List<String> result = new ArrayList<>();
		try (InputStream in = new FileInputStream(file)) {
			try (Transaction tx = kb.beginTransaction()) {
				importer.importProductData(in);
				tx.commit();
			}
		} catch (Throwable ex) {
			StringWriter trace = new StringWriter();
			ex.printStackTrace(new PrintWriter(trace));
			result.add("EXCEPTION " + trace.toString().strip());
		}
		for (BufferingI18NLog.Entry message : TestEtsImport.withoutMasterData(importer.getMessages())) {
			if (message.getLevel() == Level.WARN || message.getLevel() == Level.ERROR
				|| message.getLevel() == Level.FATAL) {
				result.add(message.getLevel() + " " + text(message));
			}
		}
		return result;
	}

	private static String text(BufferingI18NLog.Entry message) {
		Object key = message.getMessage();
		return key instanceof ResKey resKey
			? ResourcesModule.getInstance().getBundle(Locale.ENGLISH).getString(resKey)
			: String.valueOf(key);
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestProductDataDirectory.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
