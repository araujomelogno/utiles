package uy.com.bay.utiles.services;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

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
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import uy.com.bay.utiles.data.JournalEntry;
import uy.com.bay.utiles.data.Operation;
import uy.com.bay.utiles.data.Source;
import uy.com.bay.utiles.data.Surveyor;

/**
 * Genera el Excel de "Movimientos de Gasto" de un encuestador (ficha del
 * encuestador en EncuestadoresView), con encabezado, columnas legibles, saldo
 * acumulado y totales.
 */
public class SurveyorMovementsExcelGenerator {

	private static final String[] HEADERS = { "Fecha", "Origen", "Detalle", "Observaciones", "Estudio", "Débito",
			"Crédito", "Saldo" };
	// Anchos en caracteres
	private static final int[] WIDTHS = { 12, 15, 45, 35, 30, 14, 14, 14 };

	private static final int COL_FECHA = 0;
	private static final int COL_ORIGEN = 1;
	private static final int COL_DETALLE = 2;
	private static final int COL_OBS = 3;
	private static final int COL_ESTUDIO = 4;
	private static final int COL_DEBITO = 5;
	private static final int COL_CREDITO = 6;
	private static final int COL_SALDO = 7;
	private static final int LAST_COL = HEADERS.length - 1;

	private static final String MONEY_FORMAT = "#,##0.00;[Red]-#,##0.00";

	// Paleta
	private static final byte[] DARK_BLUE = rgb(0x1F, 0x4E, 0x78);
	private static final byte[] LIGHT_BLUE = rgb(0xDD, 0xEB, 0xF7);
	private static final byte[] ZEBRA_GRAY = rgb(0xF2, 0xF2, 0xF2);
	private static final byte[] BORDER_GRAY = rgb(0xBF, 0xBF, 0xBF);
	private static final byte[] WHITE = rgb(0xFF, 0xFF, 0xFF);

	private static byte[] rgb(int r, int g, int b) {
		return new byte[] { (byte) r, (byte) g, (byte) b };
	}

	private static XSSFColor color(byte[] rgb) {
		return new XSSFColor(rgb, null);
	}

	private SurveyorMovementsExcelGenerator() {
	}

	public static ByteArrayOutputStream generate(Surveyor surveyor, List<JournalEntry> entries) throws IOException {
		try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			XSSFSheet sheet = workbook.createSheet("Movimientos");
			Styles st = new Styles(workbook);

			int rowNum = 0;

			// --- Título ---
			Row titleRow = sheet.createRow(rowNum++);
			titleRow.setHeightInPoints(26);
			createCell(titleRow, 0, "Movimientos de gasto", st.title);
			sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, LAST_COL));

			// --- Datos del encuestador ---
			String nombre = surveyor != null ? surveyor.getName().trim() : "";
			rowNum = infoRow(sheet, rowNum, "Encuestador", nombre, st);
			rowNum = infoRow(sheet, rowNum, "CI", surveyor != null ? surveyor.getCi() : null, st);
			rowNum = infoRow(sheet, rowNum, "SurveyToGo ID", surveyor != null ? surveyor.getSurveyToGoId() : null, st);
			rowNum = infoRow(sheet, rowNum, "Fecha de emisión", new SimpleDateFormat("dd/MM/yyyy HH:mm").format(new Date()),
					st);
			rowNum++; // fila en blanco

			// --- Encabezado de la tabla ---
			int headerRowNum = rowNum;
			Row headerRow = sheet.createRow(rowNum++);
			headerRow.setHeightInPoints(20);
			for (int i = 0; i < HEADERS.length; i++) {
				createCell(headerRow, i, HEADERS[i], st.header);
			}

			// --- Movimientos ---
			double saldo = 0;
			double totalDebito = 0;
			double totalCredito = 0;
			int index = 0;
			if (entries != null) {
				for (JournalEntry entry : entries) {
					boolean zebra = index++ % 2 == 1;
					Row row = sheet.createRow(rowNum++);

					boolean credito = entry.getOperation() == Operation.CREDITO;
					double amount = entry.getAmount();
					if (credito) {
						saldo -= amount;
						totalCredito += amount;
					} else {
						saldo += amount;
						totalDebito += amount;
					}

					Cell dateCell = row.createCell(COL_FECHA);
					if (entry.getDate() != null) {
						dateCell.setCellValue(entry.getDate());
					}
					dateCell.setCellStyle(zebra ? st.dateZebra : st.date);

					createCell(row, COL_ORIGEN, sourceLabel(entry.getSource()), zebra ? st.textZebra : st.text);
					createCell(row, COL_DETALLE, entry.getDetail(), zebra ? st.wrapZebra : st.wrap);
					createCell(row, COL_OBS, entry.getObs(), zebra ? st.wrapZebra : st.wrap);
					createCell(row, COL_ESTUDIO, entry.getStudy() != null ? entry.getStudy().getName() : null,
							zebra ? st.wrapZebra : st.wrap);

					CellStyle money = zebra ? st.moneyZebra : st.money;
					createMoneyCell(row, COL_DEBITO, credito ? null : amount, money);
					createMoneyCell(row, COL_CREDITO, credito ? amount : null, money);
					createMoneyCell(row, COL_SALDO, saldo, money);
				}
			}

			if (index == 0) {
				Row emptyRow = sheet.createRow(rowNum);
				createCell(emptyRow, 0, "Sin movimientos", st.text);
				for (int i = 1; i <= LAST_COL; i++) {
					createCell(emptyRow, i, null, st.text);
				}
				sheet.addMergedRegion(new CellRangeAddress(rowNum, rowNum, 0, LAST_COL));
				rowNum++;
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
			for (int i = 0; i < WIDTHS.length; i++) {
				sheet.setColumnWidth(i, WIDTHS[i] * 256);
			}
			sheet.createFreezePane(0, headerRowNum + 1);
			if (index > 0) {
				sheet.setAutoFilter(new CellRangeAddress(headerRowNum, lastDataRow, 0, LAST_COL));
			}
			sheet.setDisplayGridlines(false);

			PrintSetup ps = sheet.getPrintSetup();
			ps.setLandscape(true);
			ps.setPaperSize(PrintSetup.A4_PAPERSIZE);
			ps.setFitWidth((short) 1);
			ps.setFitHeight((short) 0);
			sheet.setFitToPage(true);
			sheet.setRepeatingRows(new CellRangeAddress(headerRowNum, headerRowNum, -1, -1));
			sheet.setHorizontallyCenter(true);

			workbook.write(out);
			return out;
		}
	}

	private static int infoRow(XSSFSheet sheet, int rowNum, String label, String value, Styles st) {
		Row row = sheet.createRow(rowNum);
		createCell(row, 0, label, st.infoLabel);
		createCell(row, 2, value, st.infoValue);
		sheet.addMergedRegion(new CellRangeAddress(rowNum, rowNum, 0, 1));
		sheet.addMergedRegion(new CellRangeAddress(rowNum, rowNum, 2, 4));
		return rowNum + 1;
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

	/** Estilos reutilizados (POI limita la cantidad de estilos por libro). */
	private static final class Styles {
		final CellStyle title;
		final CellStyle infoLabel;
		final CellStyle infoValue;
		final CellStyle header;
		final CellStyle text;
		final CellStyle textZebra;
		final CellStyle wrap;
		final CellStyle wrapZebra;
		final CellStyle date;
		final CellStyle dateZebra;
		final CellStyle money;
		final CellStyle moneyZebra;
		final CellStyle totalLabel;
		final CellStyle totalMoney;

		Styles(XSSFWorkbook wb) {
			DataFormat df = wb.createDataFormat();

			XSSFFont titleFont = wb.createFont();
			titleFont.setBold(true);
			titleFont.setFontHeightInPoints((short) 16);
			titleFont.setColor(color(DARK_BLUE));
			XSSFCellStyle titleStyle = wb.createCellStyle();
			titleStyle.setFont(titleFont);
			titleStyle.setVerticalAlignment(VerticalAlignment.CENTER);
			title = titleStyle;

			XSSFFont boldFont = wb.createFont();
			boldFont.setBold(true);
			XSSFCellStyle infoLabelStyle = wb.createCellStyle();
			infoLabelStyle.setFont(boldFont);
			infoLabel = infoLabelStyle;
			infoValue = wb.createCellStyle();

			XSSFFont headerFont = wb.createFont();
			headerFont.setBold(true);
			headerFont.setColor(color(WHITE));
			XSSFCellStyle headerStyle = wb.createCellStyle();
			headerStyle.setFont(headerFont);
			headerStyle.setFillForegroundColor(color(DARK_BLUE));
			headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			headerStyle.setAlignment(HorizontalAlignment.CENTER);
			headerStyle.setVerticalAlignment(VerticalAlignment.CENTER);
			borders(headerStyle);
			header = headerStyle;

			text = body(wb, false);
			textZebra = body(wb, true);

			wrap = body(wb, false);
			wrap.setWrapText(true);
			wrapZebra = body(wb, true);
			wrapZebra.setWrapText(true);

			date = body(wb, false);
			date.setDataFormat(df.getFormat("dd/MM/yyyy"));
			date.setAlignment(HorizontalAlignment.CENTER);
			dateZebra = body(wb, true);
			dateZebra.setDataFormat(df.getFormat("dd/MM/yyyy"));
			dateZebra.setAlignment(HorizontalAlignment.CENTER);

			money = body(wb, false);
			money.setDataFormat(df.getFormat(MONEY_FORMAT));
			moneyZebra = body(wb, true);
			moneyZebra.setDataFormat(df.getFormat(MONEY_FORMAT));

			XSSFCellStyle totalLabelStyle = wb.createCellStyle();
			totalLabelStyle.setFont(boldFont);
			totalLabelStyle.setFillForegroundColor(color(LIGHT_BLUE));
			totalLabelStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
			totalLabelStyle.setAlignment(HorizontalAlignment.RIGHT);
			totalLabelStyle.setVerticalAlignment(VerticalAlignment.CENTER);
			borders(totalLabelStyle);
			totalLabelStyle.setBorderTop(BorderStyle.MEDIUM);
			totalLabelStyle.setTopBorderColor(color(DARK_BLUE));
			totalLabel = totalLabelStyle;

			XSSFCellStyle totalMoneyStyle = wb.createCellStyle();
			totalMoneyStyle.cloneStyleFrom(totalLabelStyle);
			totalMoneyStyle.setDataFormat(df.getFormat(MONEY_FORMAT));
			totalMoney = totalMoneyStyle;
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
