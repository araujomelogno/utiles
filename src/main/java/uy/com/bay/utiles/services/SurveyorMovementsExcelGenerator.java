package uy.com.bay.utiles.services;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFHyperlink;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import uy.com.bay.utiles.data.JournalEntry;
import uy.com.bay.utiles.data.Operation;
import uy.com.bay.utiles.data.Source;
import uy.com.bay.utiles.data.Surveyor;
import uy.com.bay.utiles.data.SurveyorMovementDTO;

/**
 * Genera los Excel de movimientos de gasto de encuestadores:
 * <ul>
 * <li>{@link #generate(Surveyor, List)}: movimientos de un encuestador (ficha
 * del encuestador en EncuestadoresView).</li>
 * <li>{@link #generateBalancesReport(List, List)}: hoja "Saldos" con todos los
 * encuestadores, donde cada nombre es un link a una hoja con sus
 * movimientos.</li>
 * </ul>
 */
public class SurveyorMovementsExcelGenerator {

	// --- Hoja de movimientos ---
	private static final String[] MOV_HEADERS = { "Fecha", "Origen", "Detalle", "Observaciones", "Estudio", "Débito",
			"Crédito", "Saldo" };
	private static final int[] MOV_WIDTHS = { 12, 15, 45, 35, 30, 14, 14, 14 };
	private static final int COL_FECHA = 0;
	private static final int COL_ORIGEN = 1;
	private static final int COL_DETALLE = 2;
	private static final int COL_OBS = 3;
	private static final int COL_ESTUDIO = 4;
	private static final int COL_DEBITO = 5;
	private static final int COL_CREDITO = 6;
	private static final int COL_SALDO = 7;
	private static final int MOV_LAST_COL = MOV_HEADERS.length - 1;

	// --- Hoja de saldos ---
	private static final String SUMMARY_SHEET = "Saldos";
	private static final String[] SUM_HEADERS = { "Encuestador", "CI", "SurveyToGo ID", "Movimientos", "Débitos",
			"Créditos", "Saldo", "Saldo en ficha" };
	private static final int[] SUM_WIDTHS = { 40, 14, 16, 13, 15, 15, 15, 15 };
	private static final int SUM_COL_NAME = 0;
	private static final int SUM_COL_CI = 1;
	private static final int SUM_COL_STG = 2;
	private static final int SUM_COL_COUNT = 3;
	private static final int SUM_COL_DEBITO = 4;
	private static final int SUM_COL_CREDITO = 5;
	private static final int SUM_COL_SALDO = 6;
	private static final int SUM_COL_FICHA = 7;
	private static final int SUM_LAST_COL = SUM_HEADERS.length - 1;

	private static final String MONEY_FORMAT = "#,##0.00;[Red]-#,##0.00";
	/** Tolerancia para considerar que dos saldos coinciden. */
	private static final double EPSILON = 0.005;

	// Paleta
	private static final byte[] DARK_BLUE = rgb(0x1F, 0x4E, 0x78);
	private static final byte[] LIGHT_BLUE = rgb(0xDD, 0xEB, 0xF7);
	private static final byte[] ZEBRA_GRAY = rgb(0xF2, 0xF2, 0xF2);
	private static final byte[] BORDER_GRAY = rgb(0xBF, 0xBF, 0xBF);
	private static final byte[] HINT_GRAY = rgb(0x7F, 0x7F, 0x7F);
	private static final byte[] WARNING = rgb(0xFF, 0xE6, 0x99);
	private static final byte[] LINK_BLUE = rgb(0x05, 0x63, 0xC1);
	private static final byte[] WHITE = rgb(0xFF, 0xFF, 0xFF);

	private SurveyorMovementsExcelGenerator() {
	}

	// =====================================================================
	// API pública
	// =====================================================================

	/** Excel con los movimientos de un único encuestador. */
	public static ByteArrayOutputStream generate(Surveyor surveyor, List<JournalEntry> entries) throws IOException {
		List<SurveyorMovementDTO> movements = new ArrayList<>();
		if (entries != null) {
			for (JournalEntry entry : entries) {
				movements.add(SurveyorMovementDTO.of(entry));
			}
		}
		try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			Styles st = new Styles(workbook);
			XSSFSheet sheet = workbook.createSheet("Movimientos");
			writeMovementsSheet(sheet, st, surveyor, movements, null);
			workbook.write(out);
			return out;
		}
	}

	/**
	 * Reporte de saldos: hoja "Saldos" con un encuestador por fila y una hoja por
	 * encuestador con sus movimientos. El nombre de cada encuestador en "Saldos" es
	 * un link a su hoja, y cada hoja tiene un link para volver.
	 *
	 * @param surveyors todos los encuestadores a listar
	 * @param movements movimientos de todos los encuestadores, ordenados por fecha
	 */
	public static ByteArrayOutputStream generateBalancesReport(List<Surveyor> surveyors,
			List<SurveyorMovementDTO> movements) throws IOException {
		Map<Long, List<SurveyorMovementDTO>> bySurveyor = new LinkedHashMap<>();
		if (movements != null) {
			for (SurveyorMovementDTO m : movements) {
				if (m.surveyorId() != null) {
					bySurveyor.computeIfAbsent(m.surveyorId(), k -> new ArrayList<>()).add(m);
				}
			}
		}

		List<Surveyor> sorted = new ArrayList<>(surveyors != null ? surveyors : List.of());
		sorted.sort(Comparator.comparing((Surveyor s) -> normalize(s.getLastName()))
				.thenComparing(s -> normalize(s.getFirstName())));

		try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			Styles st = new Styles(workbook);
			XSSFSheet summary = workbook.createSheet(SUMMARY_SHEET);

			// --- Encabezado de "Saldos" ---
			int rowNum = 0;
			Row titleRow = summary.createRow(rowNum++);
			titleRow.setHeightInPoints(26);
			createCell(titleRow, 0, "Saldos de encuestadores", st.title);
			summary.addMergedRegion(new CellRangeAddress(0, 0, 0, SUM_LAST_COL));
			rowNum = infoRow(summary, rowNum, "Fecha de emisión", now(), st, 1, 3);
			Row hintRow = summary.createRow(rowNum++);
			createCell(hintRow, 0, "Hacé clic en el nombre de un encuestador para ver sus movimientos.", st.hint);
			summary.addMergedRegion(new CellRangeAddress(hintRow.getRowNum(), hintRow.getRowNum(), 0, SUM_LAST_COL));
			rowNum++;

			int headerRowNum = rowNum;
			Row headerRow = summary.createRow(rowNum++);
			headerRow.setHeightInPoints(20);
			for (int i = 0; i < SUM_HEADERS.length; i++) {
				createCell(headerRow, i, SUM_HEADERS[i], st.header);
			}

			// --- Una fila por encuestador + su hoja ---
			Set<String> usedSheetNames = new HashSet<>();
			usedSheetNames.add(SUMMARY_SHEET.toLowerCase(Locale.ROOT));
			double totalDebito = 0, totalCredito = 0, totalSaldo = 0, totalFicha = 0;
			int totalCount = 0;
			boolean anyMismatch = false;
			int index = 0;

			for (Surveyor surveyor : sorted) {
				List<SurveyorMovementDTO> list = surveyor.getId() != null
						? bySurveyor.getOrDefault(surveyor.getId(), List.of())
						: List.of();
				double debito = 0, credito = 0;
				for (SurveyorMovementDTO m : list) {
					if (m.operation() == Operation.CREDITO) {
						credito += m.amount();
					} else {
						debito += m.amount();
					}
				}
				double saldo = debito - credito;
				double ficha = surveyor.getBalance();
				boolean mismatch = Math.abs(saldo - ficha) > EPSILON;
				anyMismatch |= mismatch;

				boolean zebra = index++ % 2 == 1;
				Row row = summary.createRow(rowNum++);
				String displayName = displayName(surveyor);

				Cell nameCell = row.createCell(SUM_COL_NAME);
				nameCell.setCellValue(displayName);
				if (!list.isEmpty()) {
					String sheetName = uniqueSheetName(displayName, usedSheetNames);
					XSSFSheet movSheet = workbook.createSheet(sheetName);
					writeMovementsSheet(movSheet, st, surveyor, list, SUMMARY_SHEET + "!A" + (row.getRowNum() + 1));
					nameCell.setHyperlink(internalLink(workbook, sheetRef(sheetName) + "!A1"));
					nameCell.setCellStyle(zebra ? st.linkZebra : st.link);
				} else {
					nameCell.setCellStyle(zebra ? st.wrapZebra : st.wrap);
				}

				createCell(row, SUM_COL_CI, surveyor.getCi(), zebra ? st.textZebra : st.text);
				createCell(row, SUM_COL_STG, surveyor.getSurveyToGoId(), zebra ? st.textZebra : st.text);
				Cell countCell = row.createCell(SUM_COL_COUNT);
				countCell.setCellValue(list.size());
				countCell.setCellStyle(zebra ? st.integerZebra : st.integer);
				createMoneyCell(row, SUM_COL_DEBITO, debito, zebra ? st.moneyZebra : st.money);
				createMoneyCell(row, SUM_COL_CREDITO, credito, zebra ? st.moneyZebra : st.money);
				createMoneyCell(row, SUM_COL_SALDO, saldo, zebra ? st.moneyBoldZebra : st.moneyBold);
				createMoneyCell(row, SUM_COL_FICHA, ficha,
						mismatch ? st.moneyWarning : (zebra ? st.moneyZebra : st.money));

				totalDebito += debito;
				totalCredito += credito;
				totalSaldo += saldo;
				totalFicha += ficha;
				totalCount += list.size();
			}

			if (index == 0) {
				rowNum = emptyRow(summary, rowNum, "Sin encuestadores", SUM_LAST_COL, st);
			}
			int lastDataRow = rowNum - 1;

			// --- Totales ---
			Row totalRow = summary.createRow(rowNum++);
			totalRow.setHeightInPoints(18);
			for (int i = 0; i < SUM_COL_COUNT; i++) {
				createCell(totalRow, i, i == 0 ? "Totales" : null, st.totalLabel);
			}
			summary.addMergedRegion(
					new CellRangeAddress(totalRow.getRowNum(), totalRow.getRowNum(), 0, SUM_COL_COUNT - 1));
			Cell totalCountCell = totalRow.createCell(SUM_COL_COUNT);
			totalCountCell.setCellValue(totalCount);
			totalCountCell.setCellStyle(st.totalInteger);
			createMoneyCell(totalRow, SUM_COL_DEBITO, totalDebito, st.totalMoney);
			createMoneyCell(totalRow, SUM_COL_CREDITO, totalCredito, st.totalMoney);
			createMoneyCell(totalRow, SUM_COL_SALDO, totalSaldo, st.totalMoney);
			createMoneyCell(totalRow, SUM_COL_FICHA, totalFicha, st.totalMoney);

			if (anyMismatch) {
				rowNum++;
				Row noteRow = summary.createRow(rowNum);
				noteRow.setHeightInPoints(30);
				createCell(noteRow, 0,
						"Celdas resaltadas en amarillo: el saldo registrado en la ficha del encuestador no coincide con la suma de sus movimientos.",
						st.warningNote);
				summary.addMergedRegion(new CellRangeAddress(rowNum, rowNum, 0, SUM_LAST_COL));
			}

			// --- Formato de "Saldos" ---
			setWidths(summary, SUM_WIDTHS);
			summary.createFreezePane(0, headerRowNum + 1);
			if (index > 0) {
				summary.setAutoFilter(new CellRangeAddress(headerRowNum, lastDataRow, 0, SUM_LAST_COL));
			}
			setupPage(summary, headerRowNum, false);

			workbook.setActiveSheet(0);
			workbook.setSelectedTab(0);
			workbook.write(out);
			return out;
		}
	}

	// =====================================================================
	// Hoja de movimientos de un encuestador
	// =====================================================================

	/**
	 * @param backLinkRef si no es null, se agrega un link "Volver a Saldos" que
	 *                    apunta a esa referencia (ej. {@code Saldos!A7}).
	 */
	private static void writeMovementsSheet(XSSFSheet sheet, Styles st, Surveyor surveyor,
			List<SurveyorMovementDTO> movements, String backLinkRef) {
		XSSFWorkbook workbook = sheet.getWorkbook();
		int rowNum = 0;

		// --- Título (+ link para volver) ---
		Row titleRow = sheet.createRow(rowNum++);
		titleRow.setHeightInPoints(26);
		createCell(titleRow, 0, "Movimientos de gasto", st.title);
		if (backLinkRef != null) {
			sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, COL_ESTUDIO));
			Cell back = titleRow.createCell(COL_DEBITO);
			back.setCellValue("← Volver a " + SUMMARY_SHEET);
			back.setHyperlink(internalLink(workbook, backLinkRef));
			back.setCellStyle(st.backLink);
			sheet.addMergedRegion(new CellRangeAddress(0, 0, COL_DEBITO, MOV_LAST_COL));
		} else {
			sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, MOV_LAST_COL));
		}

		// --- Datos del encuestador ---
		rowNum = infoRow(sheet, rowNum, "Encuestador", surveyor != null ? displayName(surveyor) : "", st, 2, 4);
		rowNum = infoRow(sheet, rowNum, "CI", surveyor != null ? surveyor.getCi() : null, st, 2, 4);
		rowNum = infoRow(sheet, rowNum, "SurveyToGo ID", surveyor != null ? surveyor.getSurveyToGoId() : null, st, 2,
				4);
		rowNum = infoRow(sheet, rowNum, "Fecha de emisión", now(), st, 2, 4);
		rowNum++; // fila en blanco

		// --- Encabezado de la tabla ---
		int headerRowNum = rowNum;
		Row headerRow = sheet.createRow(rowNum++);
		headerRow.setHeightInPoints(20);
		for (int i = 0; i < MOV_HEADERS.length; i++) {
			createCell(headerRow, i, MOV_HEADERS[i], st.header);
		}

		// --- Movimientos ---
		double saldo = 0;
		double totalDebito = 0;
		double totalCredito = 0;
		int index = 0;
		for (SurveyorMovementDTO m : movements) {
			boolean zebra = index++ % 2 == 1;
			Row row = sheet.createRow(rowNum++);

			boolean credito = m.operation() == Operation.CREDITO;
			double amount = m.amount();
			if (credito) {
				saldo -= amount;
				totalCredito += amount;
			} else {
				saldo += amount;
				totalDebito += amount;
			}

			Cell dateCell = row.createCell(COL_FECHA);
			if (m.date() != null) {
				dateCell.setCellValue(m.date());
			}
			dateCell.setCellStyle(zebra ? st.dateZebra : st.date);

			createCell(row, COL_ORIGEN, sourceLabel(m.source()), zebra ? st.textZebra : st.text);
			createCell(row, COL_DETALLE, m.detail(), zebra ? st.wrapZebra : st.wrap);
			createCell(row, COL_OBS, m.obs(), zebra ? st.wrapZebra : st.wrap);
			createCell(row, COL_ESTUDIO, m.studyName(), zebra ? st.wrapZebra : st.wrap);

			CellStyle money = zebra ? st.moneyZebra : st.money;
			createMoneyCell(row, COL_DEBITO, credito ? null : amount, money);
			createMoneyCell(row, COL_CREDITO, credito ? amount : null, money);
			createMoneyCell(row, COL_SALDO, saldo, money);
		}

		if (index == 0) {
			rowNum = emptyRow(sheet, rowNum, "Sin movimientos", MOV_LAST_COL, st);
		}
		int lastDataRow = rowNum - 1;

		// --- Totales ---
		Row totalRow = sheet.createRow(rowNum);
		totalRow.setHeightInPoints(18);
		for (int i = 0; i < COL_DEBITO; i++) {
			createCell(totalRow, i, i == 0 ? "Totales" : null, st.totalLabel);
		}
		sheet.addMergedRegion(new CellRangeAddress(rowNum, rowNum, 0, COL_DEBITO - 1));
		createMoneyCell(totalRow, COL_DEBITO, totalDebito, st.totalMoney);
		createMoneyCell(totalRow, COL_CREDITO, totalCredito, st.totalMoney);
		createMoneyCell(totalRow, COL_SALDO, saldo, st.totalMoney);

		// --- Formato de hoja ---
		setWidths(sheet, MOV_WIDTHS);
		sheet.createFreezePane(0, headerRowNum + 1);
		if (index > 0) {
			sheet.setAutoFilter(new CellRangeAddress(headerRowNum, lastDataRow, 0, MOV_LAST_COL));
		}
		setupPage(sheet, headerRowNum, true);
	}

	// =====================================================================
	// Helpers
	// =====================================================================

	private static int infoRow(XSSFSheet sheet, int rowNum, String label, String value, Styles st, int valueFrom,
			int valueTo) {
		Row row = sheet.createRow(rowNum);
		createCell(row, 0, label, st.infoLabel);
		createCell(row, valueFrom, value, st.infoValue);
		if (valueFrom > 1) {
			sheet.addMergedRegion(new CellRangeAddress(rowNum, rowNum, 0, valueFrom - 1));
		}
		sheet.addMergedRegion(new CellRangeAddress(rowNum, rowNum, valueFrom, valueTo));
		return rowNum + 1;
	}

	private static int emptyRow(XSSFSheet sheet, int rowNum, String text, int lastCol, Styles st) {
		Row emptyRow = sheet.createRow(rowNum);
		createCell(emptyRow, 0, text, st.text);
		for (int i = 1; i <= lastCol; i++) {
			createCell(emptyRow, i, null, st.text);
		}
		sheet.addMergedRegion(new CellRangeAddress(rowNum, rowNum, 0, lastCol));
		return rowNum + 1;
	}

	private static void setWidths(XSSFSheet sheet, int[] widths) {
		for (int i = 0; i < widths.length; i++) {
			sheet.setColumnWidth(i, widths[i] * 256);
		}
	}

	private static void setupPage(XSSFSheet sheet, int headerRowNum, boolean landscape) {
		sheet.setDisplayGridlines(false);
		PrintSetup ps = sheet.getPrintSetup();
		ps.setLandscape(landscape);
		ps.setPaperSize(PrintSetup.A4_PAPERSIZE);
		ps.setFitWidth((short) 1);
		ps.setFitHeight((short) 0);
		sheet.setFitToPage(true);
		sheet.setRepeatingRows(new CellRangeAddress(headerRowNum, headerRowNum, -1, -1));
		sheet.setHorizontallyCenter(true);
	}

	private static XSSFHyperlink internalLink(XSSFWorkbook workbook, String ref) {
		XSSFHyperlink link = workbook.getCreationHelper().createHyperlink(HyperlinkType.DOCUMENT);
		link.setAddress(ref);
		return link;
	}

	/** Referencia a una hoja apta para links: 'Nombre con espacios'. */
	private static String sheetRef(String sheetName) {
		return "'" + sheetName.replace("'", "''") + "'";
	}

	/** Nombre de hoja válido (máx. 31 caracteres, sin caracteres prohibidos) y único. */
	private static String uniqueSheetName(String base, Set<String> used) {
		String safe = WorkbookUtil.createSafeSheetName(base == null || base.isBlank() ? "Encuestador" : base.trim());
		// Excel no admite apóstrofo al inicio ni al final del nombre
		safe = safe.replaceAll("^'+|'+$", "").trim();
		if (safe.isEmpty()) {
			safe = "Encuestador";
		}
		String candidate = safe;
		int n = 2;
		while (used.contains(candidate.toLowerCase(Locale.ROOT))) {
			String suffix = " (" + n++ + ")";
			candidate = (safe.length() + suffix.length() > 31 ? safe.substring(0, 31 - suffix.length()) : safe)
					+ suffix;
		}
		used.add(candidate.toLowerCase(Locale.ROOT));
		return candidate;
	}

	/** "Apellido, Nombre" (o lo que haya). */
	private static String displayName(Surveyor s) {
		String first = s.getFirstName() != null ? s.getFirstName().trim() : "";
		String last = s.getLastName() != null ? s.getLastName().trim() : "";
		if (!last.isEmpty() && !first.isEmpty()) {
			return last + ", " + first;
		}
		String name = (last + first).trim();
		return name.isEmpty() ? (s.getLogin() != null ? s.getLogin() : "(sin nombre)") : name;
	}

	private static String normalize(String s) {
		return s == null ? ""
				: java.text.Normalizer.normalize(s.trim(), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
						.toLowerCase(Locale.ROOT);
	}

	private static String now() {
		return new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date());
	}

	private static String sourceLabel(Source source) {
		if (source == null) {
			return "";
		}
		switch (source) {
		case TRANSFERENCIA:
			return "Transferencia";
		case LIQUIDACION:
			return "Liquidación";
		case RENDICION:
			return "Rendición";
		default:
			return source.toString();
		}
	}

	private static void createCell(Row row, int col, String value, CellStyle style) {
		Cell cell = row.createCell(col);
		if (value != null) {
			cell.setCellValue(value);
		}
		cell.setCellStyle(style);
	}

	private static void createMoneyCell(Row row, int col, Double value, CellStyle style) {
		Cell cell = row.createCell(col);
		if (value != null) {
			cell.setCellValue(value);
		}
		cell.setCellStyle(style);
	}

	private static byte[] rgb(int r, int g, int b) {
		return new byte[] { (byte) r, (byte) g, (byte) b };
	}

	private static XSSFColor color(byte[] rgb) {
		return new XSSFColor(rgb, null);
	}

	// =====================================================================
	// Estilos (se crean una vez por libro: Excel limita la cantidad de estilos)
	// =====================================================================

	private static final class Styles {
		final XSSFCellStyle title;
		final XSSFCellStyle hint;
		final XSSFCellStyle infoLabel;
		final XSSFCellStyle infoValue;
		final XSSFCellStyle header;
		final XSSFCellStyle text;
		final XSSFCellStyle textZebra;
		final XSSFCellStyle wrap;
		final XSSFCellStyle wrapZebra;
		final XSSFCellStyle link;
		final XSSFCellStyle linkZebra;
		final XSSFCellStyle backLink;
		final XSSFCellStyle date;
		final XSSFCellStyle dateZebra;
		final XSSFCellStyle integer;
		final XSSFCellStyle integerZebra;
		final XSSFCellStyle money;
		final XSSFCellStyle moneyZebra;
		final XSSFCellStyle moneyBold;
		final XSSFCellStyle moneyBoldZebra;
		final XSSFCellStyle moneyWarning;
		final XSSFCellStyle warningNote;
		final XSSFCellStyle totalLabel;
		final XSSFCellStyle totalMoney;
		final XSSFCellStyle totalInteger;

		Styles(XSSFWorkbook wb) {
			DataFormat df = wb.createDataFormat();
			short moneyFmt = df.getFormat(MONEY_FORMAT);
			short dateFmt = df.getFormat("dd/MM/yyyy");
			short intFmt = df.getFormat("#,##0");

			XSSFFont titleFont = wb.createFont();
			titleFont.setBold(true);
			titleFont.setFontHeightInPoints((short) 16);
			titleFont.setColor(color(DARK_BLUE));
			title = wb.createCellStyle();
			title.setFont(titleFont);
			title.setVerticalAlignment(VerticalAlignment.CENTER);

			XSSFFont italicFont = wb.createFont();
			italicFont.setItalic(true);
			italicFont.setColor(color(HINT_GRAY));
			hint = wb.createCellStyle();
			hint.setFont(italicFont);

			XSSFFont boldFont = wb.createFont();
			boldFont.setBold(true);
			infoLabel = wb.createCellStyle();
			infoLabel.setFont(boldFont);
			infoValue = wb.createCellStyle();

			XSSFFont headerFont = wb.createFont();
			headerFont.setBold(true);
			headerFont.setColor(color(WHITE));
			header = wb.createCellStyle();
			header.setFont(headerFont);
			header.setFillForegroundColor(color(DARK_BLUE));
			header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			header.setAlignment(HorizontalAlignment.CENTER);
			header.setVerticalAlignment(VerticalAlignment.CENTER);
			borders(header);

			text = body(wb, false);
			textZebra = body(wb, true);

			wrap = body(wb, false);
			wrap.setWrapText(true);
			wrapZebra = body(wb, true);
			wrapZebra.setWrapText(true);

			XSSFFont linkFont = wb.createFont();
			linkFont.setUnderline(XSSFFont.U_SINGLE);
			linkFont.setColor(color(LINK_BLUE));
			link = body(wb, false);
			link.setFont(linkFont);
			link.setWrapText(true);
			linkZebra = body(wb, true);
			linkZebra.setFont(linkFont);
			linkZebra.setWrapText(true);

			XSSFFont backFont = wb.createFont();
			backFont.setUnderline(XSSFFont.U_SINGLE);
			backFont.setBold(true);
			backFont.setColor(color(LINK_BLUE));
			backLink = wb.createCellStyle();
			backLink.setFont(backFont);
			backLink.setAlignment(HorizontalAlignment.RIGHT);
			backLink.setVerticalAlignment(VerticalAlignment.CENTER);

			date = body(wb, false);
			date.setDataFormat(dateFmt);
			date.setAlignment(HorizontalAlignment.CENTER);
			dateZebra = body(wb, true);
			dateZebra.setDataFormat(dateFmt);
			dateZebra.setAlignment(HorizontalAlignment.CENTER);

			integer = body(wb, false);
			integer.setDataFormat(intFmt);
			integer.setAlignment(HorizontalAlignment.CENTER);
			integerZebra = body(wb, true);
			integerZebra.setDataFormat(intFmt);
			integerZebra.setAlignment(HorizontalAlignment.CENTER);

			money = body(wb, false);
			money.setDataFormat(moneyFmt);
			moneyZebra = body(wb, true);
			moneyZebra.setDataFormat(moneyFmt);
			moneyBold = body(wb, false);
			moneyBold.setDataFormat(moneyFmt);
			moneyBold.setFont(boldFont);
			moneyBoldZebra = body(wb, true);
			moneyBoldZebra.setDataFormat(moneyFmt);
			moneyBoldZebra.setFont(boldFont);

			moneyWarning = body(wb, false);
			moneyWarning.setDataFormat(moneyFmt);
			moneyWarning.setFillForegroundColor(color(WARNING));
			moneyWarning.setFillPattern(FillPatternType.SOLID_FOREGROUND);

			warningNote = wb.createCellStyle();
			warningNote.setFillForegroundColor(color(WARNING));
			warningNote.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			warningNote.setVerticalAlignment(VerticalAlignment.CENTER);
			warningNote.setWrapText(true);

			totalLabel = wb.createCellStyle();
			totalLabel.setFont(boldFont);
			totalLabel.setFillForegroundColor(color(LIGHT_BLUE));
			totalLabel.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			totalLabel.setAlignment(HorizontalAlignment.RIGHT);
			totalLabel.setVerticalAlignment(VerticalAlignment.CENTER);
			borders(totalLabel);
			totalLabel.setBorderTop(BorderStyle.MEDIUM);
			totalLabel.setTopBorderColor(color(DARK_BLUE));

			totalMoney = wb.createCellStyle();
			totalMoney.cloneStyleFrom(totalLabel);
			totalMoney.setDataFormat(moneyFmt);

			totalInteger = wb.createCellStyle();
			totalInteger.cloneStyleFrom(totalLabel);
			totalInteger.setDataFormat(intFmt);
			totalInteger.setAlignment(HorizontalAlignment.CENTER);
		}

		private static XSSFCellStyle body(XSSFWorkbook wb, boolean zebra) {
			XSSFCellStyle s = wb.createCellStyle();
			s.setVerticalAlignment(VerticalAlignment.TOP);
			borders(s);
			if (zebra) {
				s.setFillForegroundColor(color(ZEBRA_GRAY));
				s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			}
			return s;
		}

		private static void borders(XSSFCellStyle s) {
			s.setBorderTop(BorderStyle.THIN);
			s.setBorderBottom(BorderStyle.THIN);
			s.setBorderLeft(BorderStyle.THIN);
			s.setBorderRight(BorderStyle.THIN);
			XSSFColor gray = color(BORDER_GRAY);
			s.setTopBorderColor(gray);
			s.setBottomBorderColor(gray);
			s.setLeftBorderColor(gray);
			s.setRightBorderColor(gray);
		}
	}
}
