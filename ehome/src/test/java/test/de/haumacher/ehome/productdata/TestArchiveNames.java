/*
 * Copyright (c) 2026 Bernhard Haumacher
 */
package test.de.haumacher.ehome.productdata;

import static test.de.haumacher.ehome.importer.TestEtsImport.instances;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import junit.framework.Test;

import test.com.top_logic.basic.BasicTestCase;
import test.com.top_logic.basic.module.ServiceTestSetup;
import test.com.top_logic.knowledge.KBSetup;
import test.de.haumacher.ehome.etsImport.RecordingJobMonitor;
import test.de.haumacher.ehome.importer.TestEtsImport;

import com.top_logic.basic.io.binary.BinaryData;
import com.top_logic.basic.io.binary.BinaryDataFactory;
import com.top_logic.knowledge.service.KnowledgeBase;
import com.top_logic.knowledge.service.PersistencyLayer;
import com.top_logic.knowledge.service.Transaction;
import com.top_logic.knowledge.wrap.person.PersonManager;
import com.top_logic.layout.provider.LabelProviderService;
import com.top_logic.util.Resources;
import com.top_logic.util.model.ModelService;
import com.top_logic.xio.importer.binding.ApplicationModelBinding;

import de.haumacher.ehome.etsImport.ImportEtsProjectJob;
import de.haumacher.ehome.etsImport.ImportProductDataJob;
import de.haumacher.ehome.importer.ArchiveContents;
import de.haumacher.ehome.importer.Importer;
import de.haumacher.ehome.model.catalog.Baggage;

/**
 * Entry names of a product file in the encoding of the ZIP format (IBM 437) without the flag
 * marking UTF-8, as some product files of MDT name a picture of their baggage
 * (<code>M-0083/Baggages/TW_2Kanäle_75%.PNG</code>, the "ä" as byte 0x84): the import read every name as
 * UTF-8 and stopped with "malformed input".
 *
 * <p>
 * The product file is <code>TestBaggageDriver.knxprod</code> (<code>make-fixtures.py</code>), its IDs
 * and names changed from "Treiber" to "Namen" (other tests import the fixture itself), with a further
 * file of the baggage whose name has an umlaut, written by the test with its names in IBM 437
 * (Python's <code>zipfile</code> writes a name with an umlaut in UTF-8 with the flag).
 * </p>
 */
@SuppressWarnings("javadoc")
public class TestArchiveNames extends BasicTestCase {

	private static final String SOURCE = "src/test/fixtures/TestBaggageDriver.knxprod";

	private static final String NAME = "TEST_Kanäle_75%.png";

	private static final String ID = "M-0008_BG--TEST.5FKan.C3.A4le.5F75.25.2Epng";

	private static final byte[] PICTURE = "TEST picture".getBytes(StandardCharsets.US_ASCII);

	private static final Charset IBM437 = Charset.forName("IBM437");

	public void testIbm437Names() throws Exception {
		byte[] file = productFile(IBM437);
		assertEquals(IBM437, ArchiveContents.names(new ByteArrayInputStream(file)));
		assertEquals(StandardCharsets.UTF_8, ArchiveContents.names(new ByteArrayInputStream(productFile(StandardCharsets.UTF_8))));

		// The importer alone.
		KnowledgeBase kb = PersistencyLayer.getKnowledgeBase();
		Importer importer = new Importer(new ApplicationModelBinding(kb, ModelService.getApplicationModel(), false));
		try (Transaction tx = kb.beginTransaction()) {
			importer.importProductData(new ByteArrayInputStream(file));
			tx.commit();
		}
		Resources english = Resources.getInstance(Locale.ENGLISH);
		assertEquals(List.of("The product file holds no application program: only its products and the files of "
			+ "the manufacturer are imported."), TestEtsImport.withoutMasterData(importer.getMessages()).stream()
				.map(m -> english.getString(m.getMessage())).toList());
		Baggage baggage = baggage();
		assertEquals(NAME, baggage.getName());
		try (InputStream in = ((BinaryData) baggage.getContent()).getStream()) {
			assertTrue(Arrays.equals(PICTURE, in.readAllBytes()));
		}

		// The job of the view, which reads the contents of the file first.
		Map<?, ?> report = (Map<?, ?>) new RecordingJobMonitor().run(new ImportProductDataJob(null, null),
			List.of(BinaryDataFactory.createBinaryData(file, "application/zip", "Names.knxprod")));
		assertNotNull(report.get(ImportEtsProjectJob.SUMMARY));
		assertSame(baggage, baggage());
	}

	/**
	 * The fixture with the further file and its entry in the index of the baggage, the names of the
	 * entries written in the given encoding (UTF-8 with the flag, any other without it).
	 */
	private static byte[] productFile(Charset names) throws Exception {
		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		try (ZipInputStream in = new ZipInputStream(new FileInputStream(SOURCE));
				ZipOutputStream out = new ZipOutputStream(buffer, names)) {
			ZipEntry entry;
			while ((entry = in.getNextEntry()) != null) {
				// IDs and names of its own, apart from those of the fixture, which other tests import.
				byte[] content = in.readAllBytes();
				if (entry.getName().endsWith(".xml")) {
					content = rename(new String(content, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
				}
				if (entry.getName().endsWith("/Baggages.xml")) {
					content = new String(content, StandardCharsets.UTF_8).replace("</Baggages>",
						"<Baggage TargetPath=\"\" Name=\"" + NAME + "\" Id=\"" + ID + "\">"
							+ "<FileInfo TimeInfo=\"2026-11-30T12:00:00Z\" /></Baggage></Baggages>")
						.getBytes(StandardCharsets.UTF_8);
				}
				out.putNextEntry(new ZipEntry(rename(entry.getName())));
				out.write(content);
				out.closeEntry();
			}
			out.putNextEntry(new ZipEntry("M-0008/Baggages/" + NAME));
			out.write(PICTURE);
			out.closeEntry();
		}
		return buffer.toByteArray();
	}

	private static String rename(String text) {
		return text.replace("TREIBER", "NAMEN").replace("Treiber", "Namen");
	}

	private static Baggage baggage() {
		List<Baggage> result = instances("ehome.catalog:Baggage").stream().map(Baggage.class::cast)
			.filter(b -> ID.equals(b.getExtId())).toList();
		assertEquals(1, result.size());
		return result.get(0);
	}

	public static Test suite() {
		return KBSetup.getSingleKBTest(ServiceTestSetup.createSetup(TestArchiveNames.class,
			ModelService.Module.INSTANCE, LabelProviderService.Module.INSTANCE, PersonManager.Module.INSTANCE));
	}

}
