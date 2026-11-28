package uy.com.bay.utiles.views.questioncoding;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.util.FileCopyUtils;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.upload.Upload;
import com.vaadin.flow.component.upload.receivers.MemoryBuffer;
import com.vaadin.flow.data.renderer.ComponentRenderer;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.StreamResource;

import jakarta.annotation.security.RolesAllowed;
import uy.com.bay.utiles.data.ColumnMapping;
import uy.com.bay.utiles.data.QuestionEncodingTemplate;
import uy.com.bay.utiles.data.service.QuestionEncodingTemplateService;
import uy.com.bay.utiles.dto.aiencoding.QuestionAIAnswer;
import uy.com.bay.utiles.dto.aiencoding.QuestionAICode;
import uy.com.bay.utiles.dto.aiencoding.QuestionAIInput;
import uy.com.bay.utiles.dto.aiencoding.QuestionEncodingAIInput;
import uy.com.bay.utiles.dto.aiencoding.response.AssignedCode;
import uy.com.bay.utiles.dto.aiencoding.response.CodedResponse;
import uy.com.bay.utiles.dto.aiencoding.response.Coding;
import uy.com.bay.utiles.dto.aiencoding.response.Question;
import uy.com.bay.utiles.views.MainLayout;

@PageTitle("Codificación")
@Route(value = "question-coding", layout = MainLayout.class)
@RolesAllowed("ADMIN")
public class QuestionCodingView extends VerticalLayout {
	private static final Logger logger = LoggerFactory.getLogger(QuestionCodingView.class);

	private final VerticalLayout step1;
	private VerticalLayout step2;
	private final VerticalLayout step3;
	private final VerticalLayout step4;
	private List<ColumnMapping> columnMappings;
	private final ChatClient chatClient;
	private final QuestionEncodingTemplateService questionEncodingTemplateService;
	private byte[] surveyFileContent;
	private byte[] codeMappingFileContent;
	private String fileName;
	private String basePrompt;
	Grid<ColumnMapping> grid;
	private TextField templateName;

	public QuestionCodingView(ChatClient.Builder chatClientBuilder,
			QuestionEncodingTemplateService questionEncodingTemplateService) {
		this.chatClient = chatClientBuilder.build();
		this.questionEncodingTemplateService = questionEncodingTemplateService;
		try (InputStream inputStream = getClass().getResourceAsStream("/prompts/questionEncoding3.txt")) {
			byte[] byteArray = FileCopyUtils.copyToByteArray(inputStream);
			this.basePrompt = new String(byteArray, StandardCharsets.UTF_8);
		} catch (IOException e) {
			e.printStackTrace();
		}
		grid = new Grid();
		step1 = createStep1();
		step2 = createStep2();
		step3 = createStep3();
		step4 = createStep4();

		// La vista ocupa todo el alto disponible y cada paso (setSizeFull) se
		// estira sobre ese alto. Los pasos ya tienen su propio padding.
		setSizeFull();
		setPadding(false);
		setSpacing(false);
		add(step1, step2, step3, step4);
		showStep(1);
	}

	private VerticalLayout createStep1() {
		H2 header = new H2("Paso 1: Cargar archivo de estudio");
		H3 subHeader = new H3(
				"El archivo excel debe contener una columna por variable. En el encabezado debe estar el nombre de la variable");
		MemoryBuffer buffer = new MemoryBuffer();
		Upload upload = new Upload(buffer);
		templateName = new TextField("Template cargado:");
		templateName.setReadOnly(true);
		Button loadButton = new Button("Abrir template");
		loadButton.addClickListener(event -> openLoadTemplateDialog());
		loadButton.setEnabled(false);
		Button nextButton = new Button("Siguiente");

		upload.addSucceededListener(event -> {
			try (InputStream inputStream = buffer.getInputStream()) {
				fileName = event.getFileName();
				surveyFileContent = inputStream.readAllBytes();
				Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(surveyFileContent));
				Sheet sheet = workbook.getSheetAt(0);
				Row headerRow = sheet.getRow(0);
				boolean hasCaseId = false;
				if (headerRow != null) {
					for (Cell cell : headerRow) {
						if (cell.getCellType() == CellType.STRING && "CaseId".equals(cell.getStringCellValue())) {
							hasCaseId = true;
							break;
						}
					}
				}
				if (!hasCaseId) {
					surveyFileContent = null;
					upload.clearFileList();
					fileName = null;
					Notification.show("Error: el archivo no contiene una columna 'CaseId'.", 5000,
							Notification.Position.MIDDLE);
					return;
				}
				columnMappings = new ArrayList<>();
				for (Cell cell : headerRow) {
					columnMappings.add(new ColumnMapping(cell.getStringCellValue()));
				}
				grid.setItems(columnMappings);
				loadButton.setEnabled(true);
			} catch (Exception e) {
				e.printStackTrace();
				Notification.show("Error al cargar el archivo", 5000, Notification.Position.MIDDLE);
			}
		});

		nextButton.addClickListener(event -> {
			this.showStep(2);
		});

		VerticalLayout layout = new VerticalLayout(header, subHeader, upload, templateName,
				new HorizontalLayout(loadButton, nextButton));
		layout.setSizeFull();
		layout.setJustifyContentMode(JustifyContentMode.CENTER);
		layout.setDefaultHorizontalComponentAlignment(Alignment.CENTER);
		layout.getStyle().set("text-align", "center");
		return layout;
	}

	private VerticalLayout createStep2() {
		H2 header = new H2("Paso 2: Seleccionar columnas a codificar");

		Button prevButton = new Button("Anterior");
		Button nextButton = new Button("Siguiente");

		grid.addColumn(ColumnMapping::getQuestionVariable).setHeader("Encabezado");
		grid.addColumn(new ComponentRenderer<>(mapping -> {
			Checkbox checkbox = new Checkbox();
			checkbox.setValue(mapping.isToCode());
			checkbox.addValueChangeListener(event -> {
				mapping.setToCode(event.getValue());
				grid.getDataProvider().refreshItem(mapping);
			});
			return checkbox;
		})).setHeader("Codificar");

		grid.addColumn(new ComponentRenderer<>(mapping -> {
			Checkbox checkbox = new Checkbox();
			checkbox.setValue(mapping.isGenerateCodes());
			checkbox.setEnabled(mapping.isToCode());
			checkbox.addValueChangeListener(event -> {
				mapping.setGenerateCodes(event.getValue());
				grid.getDataProvider().refreshItem(mapping);
			});
			return checkbox;
		})).setHeader("Generar códigos");

		grid.addColumn(new ComponentRenderer<>(mapping -> {
			Checkbox checkbox = new Checkbox();
			checkbox.setValue(mapping.isAddCodes());
			checkbox.setEnabled(mapping.isToCode() && !mapping.isGenerateCodes());
			checkbox.addValueChangeListener(event -> {
				mapping.setAddCodes(event.getValue());
				grid.getDataProvider().refreshItem(mapping);
			});
			return checkbox;
		})).setHeader("Cod. adicional");

		grid.addColumn(new ComponentRenderer<>(mapping -> {
			TextField textField = new TextField();
			textField.setAllowedCharPattern("[0-9]");
			textField.setValue(
					mapping.getMinimumCodifications() != null ? String.valueOf(mapping.getMinimumCodifications())
							: "1");
			textField.setWidth("5ch");
			textField.getStyle().set("min-width", "5ch");
			textField.setEnabled(mapping.isToCode());
			textField.getElement().addEventListener("click", e -> {
			}).addEventData("event.stopPropagation()");
			textField.addValueChangeListener(event -> {
				String v = event.getValue();
				mapping.setMinimumCodifications(v != null && !v.isEmpty() ? Integer.parseInt(v) : 1);
			});
			return textField;
		})).setHeader("Cod.min").setWidth("10em").setFlexGrow(0);

		grid.addColumn(new ComponentRenderer<>(mapping -> {
			TextField textField = new TextField();
			textField.setAllowedCharPattern("[0-9]");
			textField.setValue(
					mapping.getMaximumCodifications() != null ? String.valueOf(mapping.getMaximumCodifications())
							: "1");
			textField.setWidth("5ch");
			textField.getStyle().set("min-width", "5ch");
			textField.setEnabled(mapping.isToCode());
			textField.getElement().addEventListener("click", e -> {
			}).addEventData("event.stopPropagation()");
			textField.addValueChangeListener(event -> {
				String v = event.getValue();
				mapping.setMaximumCodifications(v != null && !v.isEmpty() ? Integer.parseInt(v) : 1);
			});
			return textField;
		})).setHeader("Cod.max").setWidth("10em").setFlexGrow(0);

		grid.addColumn(new ComponentRenderer<>(mapping -> {
			TextField textField = new TextField();
			textField.setAllowedCharPattern("[0-9]");
			textField.setValue(mapping.getMinimunQuestionsWithCode() != null
					? String.valueOf(mapping.getMinimunQuestionsWithCode())
					: "1");
			textField.setWidth("5ch");
			textField.getStyle().set("min-width", "5ch");
			textField.setEnabled(mapping.isGenerateCodes());
			textField.getElement().addEventListener("click", e -> {
			}).addEventData("event.stopPropagation()");
			textField.addValueChangeListener(event -> {
				String v = event.getValue();
				mapping.setMinimunQuestionsWithCode(v != null && !v.isEmpty() ? Integer.parseInt(v) : 1);
			});
			return textField;
		})).setHeader("Respuestas para nueva categoría").setWidth("16em").setFlexGrow(0);
		grid.addColumn(new ComponentRenderer<>(mapping -> {
			TextArea textField = new TextArea();
			textField.setValue(mapping.getQuestion() != null ? mapping.getQuestion() : "");
			textField.setEnabled(mapping.isToCode());
			textField.addValueChangeListener(event -> mapping.setQuestion(event.getValue()));
			return textField;
		})).setHeader("Pregunta");
		grid.addColumn(new ComponentRenderer<>(mapping -> {
			TextArea textField = new TextArea();
			textField.setValue(mapping.getFineTuning() != null ? mapping.getFineTuning() : "");
			textField.setEnabled(mapping.isToCode());
			textField.addValueChangeListener(event -> mapping.setFineTuning(event.getValue()));
			return textField;
		})).setHeader("Fine Tuning ");

		prevButton.addClickListener(event -> showStep(1));

		nextButton.addClickListener(event -> {
			if (templateName.getValue() == null || templateName.getValue().isEmpty()) {
				this.showStep(3);
			} else {
				this.showStep(4);
			}
		});

		VerticalLayout layout = new VerticalLayout(header, grid, new HorizontalLayout(prevButton, nextButton));
		layout.setSizeFull();
		// La grilla toma todo el alto libre entre el título y los botones
		grid.setSizeFull();
		layout.setFlexGrow(1, grid);
		layout.setJustifyContentMode(JustifyContentMode.CENTER);
		layout.setDefaultHorizontalComponentAlignment(Alignment.CENTER);
		layout.getStyle().set("text-align", "center");
		return layout;
	}

	private VerticalLayout createStep3() {
		H2 header = new H2("Paso 3: Cargar archivo de mapeo de códigos");
		H3 subHeader = new H3(
				"El archivo excel debe contener una columna por variable a codificar. En el encabezado debe debe tener el formato 'NombreVariable-CODIGO'");
		MemoryBuffer buffer = new MemoryBuffer();
		Upload upload = new Upload(buffer);
		Button prevButton = new Button("Anterior");
		Button nextButton = new Button("Siguiente");

		upload.addSucceededListener(event -> {
			try (InputStream inputStream = buffer.getInputStream()) {
				nextButton.setEnabled(true);
				codeMappingFileContent = inputStream.readAllBytes();
				Workbook workbook = new XSSFWorkbook(new ByteArrayInputStream(codeMappingFileContent));
				Sheet sheet = workbook.getSheetAt(0);
				Row headerRow = sheet.getRow(0);
				List<String> headers = new ArrayList<>();
				DataFormatter headerFormatter = new DataFormatter();
				for (Cell cell : headerRow) {
					headers.add(headerFormatter.formatCellValue(cell).trim());
				}

				List<ColumnMapping> selected = columnMappings.stream().filter(ColumnMapping::isToCode)
						.collect(Collectors.toList());
				boolean allHeadersValid = true;
				for (ColumnMapping mapping : selected) {
					String originalName = mapping.getQuestionVariable() != null ? mapping.getQuestionVariable() : "";
					String expectedHeader = (originalName + "-CODIGO").trim();
					boolean headerFound = headers.stream().anyMatch(h -> h.equalsIgnoreCase(expectedHeader));
					if (!headerFound && !mapping.isGenerateCodes()) {
						allHeadersValid = false;
						logger.warn("no se encontró " + originalName + "-CODIGO");
						break;
					}
				}
				if (allHeadersValid) {
					Notification.show("Validación exitosa");
				} else {
					Notification
							.show("Error de validación: El archivo de mapeo de códigos no tiene el formato correcto.");
					logger.warn("Error de validación: El archivo de mapeo de códigos no tiene el formato correcto.");
					nextButton.setEnabled(false);
				}

			} catch (Exception e) {
				e.printStackTrace();
				logger.warn(e.getMessage());
				Notification.show("Error al leer el archivo de mapeo de códigos.");
				nextButton.setEnabled(false);
			}
		});

		prevButton.addClickListener(event -> showStep(2));
		nextButton.addClickListener(event -> showStep(4));

		VerticalLayout layout = new VerticalLayout(header, subHeader, upload,
				new HorizontalLayout(prevButton, nextButton));
		layout.setSizeFull();
		layout.setJustifyContentMode(JustifyContentMode.CENTER);
		layout.setDefaultHorizontalComponentAlignment(Alignment.CENTER);
		layout.getStyle().set("text-align", "center");
		return layout;
	}

	private VerticalLayout createStep4() {
		H2 header = new H2("Paso 4: Procesar codificación");
		Button prevButton = new Button("Anterior");
		Button saveButton = new Button("Guardar template");

		Button processButton = new Button("Procesar");
		Button downloadButton = new Button("Descargar");
		downloadButton.setVisible(false);

		Anchor downloadLink = new Anchor();
		downloadLink.getElement().setAttribute("download", true);
		downloadLink.add(downloadButton);

		saveButton.addClickListener(event -> openSaveTemplateDialog());

		processButton.addClickListener(event -> {
			ProgressDialog dialog = new ProgressDialog();
			dialog.open();
			Workbook surveyWorkbook = null;
			List<String> failedBatches = new ArrayList<>();
			try {

				surveyWorkbook = new XSSFWorkbook(new ByteArrayInputStream(surveyFileContent));

				Workbook codeMappingWorkbook = null;
				if (codeMappingFileContent != null)
					codeMappingWorkbook = new XSSFWorkbook(new ByteArrayInputStream(codeMappingFileContent));

				List<ColumnMapping> selected = columnMappings.stream().filter(ColumnMapping::isToCode)
						.collect(Collectors.toList());
				int total = selected.size();
				int processed = 0;
				QuestionEncodingAIInput aiInput = new QuestionEncodingAIInput();

				for (ColumnMapping mapping : selected) {
					QuestionAIInput question = new QuestionAIInput();
					question.setQuestion_text(mapping.getQuestion());
					question.setQuestion_id(mapping.getQuestionVariable());
					question.setAddCodes(mapping.isAddCodes());
					question.setQuestion_fineTunning(mapping.getFineTuning());
					question.setMaximumCodifications(mapping.getMaximumCodifications());
					question.setMinimumCodifications(mapping.getMinimumCodifications());
					question.setMinimunQuestionsWithCode(mapping.getMinimunQuestionsWithCode());

					String columnName = mapping.getQuestionVariable();

					List<String> questionCodes = getColumnValues(codeMappingWorkbook, columnName + "-CODIGO");

					for (String questionCode : questionCodes) {
						QuestionAICode qCode = new QuestionAICode();
						qCode.setCode(questionCode);
						question.getCodes().add(qCode);
					}

					// Extract data for the prompt (sin respuestas vacías)
					Map<String, String> questionResponses = getColumnDataMapByRepsonseId(surveyWorkbook,
							mapping.getQuestionVariable());
					if (questionResponses.isEmpty()) {
						logger.warn("No hay respuestas no vacías para {}, se omite la codificación", columnName);
						Notification.show("No hay respuestas para codificar en " + columnName + ", se omite.");
						continue;
					}
					aiInput.getQuestions().add(question);
					Integer size = questionResponses.size();
					int batchSize = 50;
					int iterCount = (size + batchSize - 1) / batchSize;
					for (int i = 0; i < iterCount; i++) {
						Integer row = 1 + i * batchSize;

						for (int j = i * batchSize; j < batchSize * (i + 1) && j < questionResponses.size(); j++) {
							String caseId = questionResponses.keySet().toArray()[j].toString();
							String answer = questionResponses.get(caseId);
							QuestionAIAnswer aianswer = new QuestionAIAnswer();
							aianswer.setAnswer(answer);
							aianswer.setResponse_id(caseId);
							question.getResponses().add(aianswer);
							row++;

						}

						///// ag
						ObjectMapper objectMapper = new ObjectMapper();
						String json = objectMapper.writeValueAsString(aiInput);
						String formattedPrompt = basePrompt.formatted(json);
						System.out.println("PROMPT" + formattedPrompt);
						try {
							String response = callChatClientWithRetry(formattedPrompt);
							logger.info("RESPONSE:\n{}", response);

							System.out.println("RESPONSE" + response);
							List<QuestionAICode> usedCodes = this.updateSurveyWithCodedResponses(surveyWorkbook,
									response);
							for (QuestionAICode u : usedCodes)// agrego los códigos utilizados para los siguientes llamados 
								if (!question.getCodes().contains(u))
									question.getCodes().add(u);
						} catch (TransientAiException aiEx) {
							String label = columnName + " (lote " + (i + 1) + "/" + iterCount + ")";
							failedBatches.add(label);
							logger.error("Servicio AI no disponible para {} tras varios reintentos: {}", label,
									aiEx.getMessage());
						}
						// limpio las respuestas
						question.getResponses().clear();

						///

					}
					aiInput.getQuestions().clear();
				}

			} catch (Exception e) {
				e.printStackTrace();
				Notification.show("Error al procesar los archivos. " + e.getMessage());
			}

			if (!failedBatches.isEmpty()) {
				String msg = "Algunos lotes no pudieron procesarse por errores del servicio AI (HTTP 502/transitorio): "
						+ String.join(", ", failedBatches);
				logger.warn(msg);
				Notification.show(msg, 10000, Notification.Position.MIDDLE);
			}

			dialog.getHeaderComponent().setText("Proceso completado");
			downloadButton.setVisible(true);
			if (surveyWorkbook != null) {
				addVariablesAndCodesSheets(surveyWorkbook);
				downloadLink.setHref(createExcelStreamResource(surveyWorkbook));
			}
		});

		prevButton.addClickListener(event -> showStep(3));

		VerticalLayout layout = new VerticalLayout(header,
				new HorizontalLayout(prevButton, saveButton, processButton, downloadLink));
		layout.setSizeFull();
		layout.setJustifyContentMode(JustifyContentMode.CENTER);
		layout.setDefaultHorizontalComponentAlignment(Alignment.CENTER);
		layout.getStyle().set("text-align", "center");
		return layout;
	}

	private void openSaveTemplateDialog() {
		Dialog dialog = new Dialog();
		dialog.setHeaderTitle("Guardar template");

		TextField nameField = new TextField("Nombre del template a guardar");
		nameField.setWidthFull();

		Button cancelButton = new Button("Cancelar", e -> dialog.close());
		Button saveDialogButton = new Button("Guardar", e -> {
			String name = nameField.getValue();
			if (name == null || name.trim().isEmpty()) {
				Notification.show("Debe ingresar un nombre");
				return;
			}
			QuestionEncodingTemplate template = new QuestionEncodingTemplate();
			template.setCreated(LocalDate.now());
			template.setName(name);
			template.setCodeMappingFileContent(codeMappingFileContent);
			if (columnMappings != null) {
				for (ColumnMapping mapping : columnMappings) {
					mapping.setQuestionEncodingTemplate(template);
					template.getColumnMappings().add(mapping);
				}
			}
			questionEncodingTemplateService.save(template);
			Notification.show("Template guardado");
			dialog.close();
		});

		dialog.add(new VerticalLayout(nameField));
		dialog.getFooter().add(cancelButton, saveDialogButton);
		dialog.open();
	}

	private void openLoadTemplateDialog() {
		Dialog dialog = new Dialog();
		dialog.setHeaderTitle("Abrir template");
		dialog.setWidth("680px");

		Grid<QuestionEncodingTemplate> templateGrid = new Grid<>();
		templateGrid.setItems(questionEncodingTemplateService.findAll());
		templateGrid.addColumn(QuestionEncodingTemplate::getName).setHeader("Nombre");
		templateGrid.addColumn(new ComponentRenderer<>(template -> {
			Button deleteButton = new Button("Borrar");
			deleteButton.addClickListener(e -> {
				questionEncodingTemplateService.delete(template);
				templateGrid.setItems(questionEncodingTemplateService.findAll());
				Notification.show("Template borrado");
			});
			return deleteButton;
		})).setHeader("Acciones");

		Button cancelButton = new Button("Cancelar", e -> dialog.close());
		Button openButton = new Button("Abrir", e -> {
			QuestionEncodingTemplate selected = templateGrid.asSingleSelect().getValue();
			if (selected == null) {
				Notification.show("Debe seleccionar un template");
				return;
			}
			templateName.setValue(selected.getName() != null ? selected.getName() : "");
			columnMappings = selected.getColumnMappings();
			grid.setItems(columnMappings);

			codeMappingFileContent = selected.getCodeMappingFileContent();
			Workbook workbook;
			try {
				workbook = new XSSFWorkbook(new ByteArrayInputStream(codeMappingFileContent));

				Sheet sheet = workbook.getSheetAt(0);
				Row headerRow = sheet.getRow(0);
				List<String> headers = new ArrayList<>();
				DataFormatter headerFormatter = new DataFormatter();
				for (Cell cell : headerRow) {
					headers.add(headerFormatter.formatCellValue(cell).trim());
				}

				List<ColumnMapping> selectedMappings = columnMappings.stream().filter(ColumnMapping::isToCode)
						.collect(Collectors.toList());
				boolean allHeadersValid = true;
				for (ColumnMapping mapping : selectedMappings) {
					String originalName = mapping.getQuestionVariable() != null ? mapping.getQuestionVariable() : "";
					String expectedHeader = (originalName + "-CODIGO").trim();
					boolean headerFound = headers.stream().anyMatch(h -> h.equalsIgnoreCase(expectedHeader));
					if (!headerFound && !mapping.isGenerateCodes()) {
						allHeadersValid = false;
						logger.warn("no se encontró " + originalName + "-CODIGO");
						break;
					}
				}
				if (allHeadersValid) {
					Notification.show("Validación exitosa");
				} else {
					Notification
							.show("Error de validación: El archivo de mapeo de códigos no tiene el formato correcto.");
					logger.warn("Error de validación: El archivo de mapeo de códigos no tiene el formato correcto.");
				}

				dialog.close();
			} catch (IOException e1) {
				Notification.show("Error al cargar el template");
				logger.warn("Error al cargar el tempalte" + e1.getMessage());
				e1.printStackTrace();
			}
		});

		dialog.add(new VerticalLayout(templateGrid));
		dialog.getFooter().add(cancelButton, openButton);
		dialog.open();
	}

	private StreamResource createExcelStreamResource(Workbook workbook) {
		return new StreamResource(fileName + "_codificada.xlsx", () -> {
			try {
				reorderColumnsAlphabetically(workbook);
				ByteArrayOutputStream bos = new ByteArrayOutputStream();
				workbook.write(bos);
				workbook.close();
				return new ByteArrayInputStream(bos.toByteArray());
			} catch (IOException e) {
				e.printStackTrace();
				return null;
			}
		});
	}

	private static void addVariablesAndCodesSheets(Workbook workbook) {
		Sheet sourceSheet = workbook.getSheetAt(0);
		if (sourceSheet == null) {
			return;
		}
		Row headerRow = sourceSheet.getRow(0);
		if (headerRow == null) {
			return;
		}

		DataFormatter formatter = new DataFormatter();
		int columnCount = headerRow.getLastCellNum();

		int caseIdColumnIndex = -1;
		List<Integer> codigoColumnIndices = new ArrayList<>();
		List<String> codigoHeaders = new ArrayList<>();

		for (int i = 0; i < columnCount; i++) {
			Cell cell = headerRow.getCell(i);
			if (cell == null) {
				continue;
			}
			String header = formatter.formatCellValue(cell).trim();
			if ("CaseId".equalsIgnoreCase(header)) {
				caseIdColumnIndex = i;
			}
			if (header.endsWith("-CODIGO")) {
				codigoColumnIndices.add(i);
				codigoHeaders.add(header);
			}
		}

		int existingVariablesIdx = workbook.getSheetIndex("Variables");
		if (existingVariablesIdx != -1) {
			workbook.removeSheetAt(existingVariablesIdx);
		}
		int existingCodigosIdx = workbook.getSheetIndex("Códigos");
		if (existingCodigosIdx != -1) {
			workbook.removeSheetAt(existingCodigosIdx);
		}

		Sheet variablesSheet = workbook.createSheet("Variables");
		Row variablesHeader = variablesSheet.createRow(0);
		int vCol = 0;
		variablesHeader.createCell(vCol++).setCellValue("CaseId");
		for (String h : codigoHeaders) {
			variablesHeader.createCell(vCol++).setCellValue(h);
		}

		int lastRowNum = sourceSheet.getLastRowNum();
		for (int r = 1; r <= lastRowNum; r++) {
			Row sourceRow = sourceSheet.getRow(r);
			if (sourceRow == null) {
				continue;
			}
			Row targetRow = variablesSheet.createRow(r);
			int tCol = 0;
			if (caseIdColumnIndex != -1) {
				Cell caseIdCell = sourceRow.getCell(caseIdColumnIndex);
				String caseIdValue = caseIdCell != null ? formatter.formatCellValue(caseIdCell) : "";
				targetRow.createCell(tCol).setCellValue(caseIdValue);
			}
			tCol++;
			for (Integer sourceIdx : codigoColumnIndices) {
				Cell sourceCell = sourceRow.getCell(sourceIdx);
				String value = sourceCell != null ? formatter.formatCellValue(sourceCell) : "";
				targetRow.createCell(tCol++).setCellValue(extractCodePart(value));
			}
		}

		Sheet codigosSheet = workbook.createSheet("Códigos");
		Row codigosHeader = codigosSheet.createRow(0);
		int cCol = 0;
		List<List<String[]>> distinctValuesPerColumn = new ArrayList<>();
		for (int k = 0; k < codigoColumnIndices.size(); k++) {
			Integer sourceIdx = codigoColumnIndices.get(k);
			String codigoHeader = codigoHeaders.get(k);
			String etiquetaHeader = codigoHeader.substring(0, codigoHeader.length() - "-CODIGO".length())
					+ "-ETIQUETA";
			codigosHeader.createCell(cCol++).setCellValue(codigoHeader);
			codigosHeader.createCell(cCol++).setCellValue(etiquetaHeader);

			LinkedHashMap<String, String[]> distinct = new LinkedHashMap<>();
			for (int r = 1; r <= lastRowNum; r++) {
				Row sourceRow = sourceSheet.getRow(r);
				if (sourceRow == null) {
					continue;
				}
				Cell sourceCell = sourceRow.getCell(sourceIdx);
				if (sourceCell == null) {
					continue;
				}
				String value = formatter.formatCellValue(sourceCell);
				if (value == null || value.trim().isEmpty()) {
					continue;
				}
				if (!distinct.containsKey(value)) {
					distinct.put(value, new String[] { extractCodePart(value), extractLabelPart(value) });
				}
			}
			distinctValuesPerColumn.add(new ArrayList<>(distinct.values()));
		}

		int maxValues = 0;
		for (List<String[]> list : distinctValuesPerColumn) {
			if (list.size() > maxValues) {
				maxValues = list.size();
			}
		}

		for (int r = 0; r < maxValues; r++) {
			Row row = codigosSheet.createRow(r + 1);
			int rCol = 0;
			for (List<String[]> values : distinctValuesPerColumn) {
				if (r < values.size()) {
					String[] pair = values.get(r);
					row.createCell(rCol).setCellValue(pair[0]);
					row.createCell(rCol + 1).setCellValue(pair[1]);
				}
				rCol += 2;
			}
		}
	}

	private static int firstSplitIndex(String value) {
		int dotIdx = value.indexOf('.');
		int dashIdx = value.indexOf('-');
		if (dotIdx == -1 && dashIdx == -1) {
			return -1;
		}
		if (dotIdx == -1) {
			return dashIdx;
		}
		if (dashIdx == -1) {
			return dotIdx;
		}
		return Math.min(dotIdx, dashIdx);
	}

	private static String extractCodePart(String value) {
		if (value == null) {
			return "";
		}
		int splitIdx = firstSplitIndex(value);
		if (splitIdx == -1) {
			return value.trim();
		}
		return value.substring(0, splitIdx).trim();
	}

	private static String extractLabelPart(String value) {
		if (value == null) {
			return "";
		}
		int splitIdx = firstSplitIndex(value);
		if (splitIdx == -1) {
			return "";
		}
		return value.substring(splitIdx + 1).trim();
	}

	private static void reorderColumnsAlphabetically(Workbook workbook) {
		Sheet sheet = workbook.getSheetAt(0);
		Row headerRow = sheet.getRow(0);
		if (headerRow == null) {
			return;
		}

		int columnCount = headerRow.getLastCellNum();
		if (columnCount <= 0) {
			return;
		}

		List<Integer> sortedIndices = new ArrayList<>();
		for (int i = 0; i < columnCount; i++) {
			sortedIndices.add(i);
		}
		sortedIndices.sort((a, b) -> {
			String nameA = getHeaderName(headerRow, a);
			String nameB = getHeaderName(headerRow, b);
			return nameA.compareToIgnoreCase(nameB);
		});

		boolean alreadySorted = true;
		for (int i = 0; i < sortedIndices.size(); i++) {
			if (sortedIndices.get(i) != i) {
				alreadySorted = false;
				break;
			}
		}
		if (alreadySorted) {
			return;
		}

		int lastRowNum = sheet.getLastRowNum();
		List<List<Object>> allData = new ArrayList<>();
		for (int rowIdx = 0; rowIdx <= lastRowNum; rowIdx++) {
			Row row = sheet.getRow(rowIdx);
			List<Object> rowData = new ArrayList<>();
			for (int colIdx = 0; colIdx < columnCount; colIdx++) {
				rowData.add(readCellValue(row != null ? row.getCell(colIdx) : null));
			}
			allData.add(rowData);
		}

		for (int rowIdx = 0; rowIdx <= lastRowNum; rowIdx++) {
			Row row = sheet.getRow(rowIdx);
			if (row == null) {
				row = sheet.createRow(rowIdx);
			}
			List<Object> rowData = allData.get(rowIdx);
			for (int newColIdx = 0; newColIdx < sortedIndices.size(); newColIdx++) {
				Object value = rowData.get(sortedIndices.get(newColIdx));
				Cell cell = row.getCell(newColIdx);
				if (cell == null) {
					cell = row.createCell(newColIdx);
				}
				writeCellValue(cell, value);
			}
		}
	}

	private static String getHeaderName(Row headerRow, int columnIndex) {
		Cell cell = headerRow.getCell(columnIndex);
		if (cell == null || cell.getCellType() != CellType.STRING) {
			return "";
		}
		return cell.getStringCellValue();
	}

	private static Object readCellValue(Cell cell) {
		if (cell == null) {
			return null;
		}
		switch (cell.getCellType()) {
		case STRING:
			return cell.getStringCellValue();
		case NUMERIC:
			return cell.getNumericCellValue();
		case BOOLEAN:
			return cell.getBooleanCellValue();
		default:
			return null;
		}
	}

	private static void writeCellValue(Cell cell, Object value) {
		if (value == null) {
			cell.setBlank();
		} else if (value instanceof Double) {
			cell.setCellValue((Double) value);
		} else if (value instanceof Boolean) {
			cell.setCellValue((Boolean) value);
		} else {
			cell.setCellValue(value.toString());
		}
	}

	private void showStep(int step) {
		step1.setVisible(step == 1);
		step2.setVisible(step == 2);
		step3.setVisible(step == 3);
		step4.setVisible(step == 4);
	}

	private String callChatClientWithRetry(String prompt) {
		int maxAttempts = 3;
		long backoffMs = 5_000L;
		TransientAiException lastException = null;
		for (int attempt = 1; attempt <= maxAttempts; attempt++) {
			try {
				return chatClient.prompt().user(prompt).call().content().replace("```json", "").replace("```", "");
			} catch (TransientAiException e) {
				lastException = e;
				logger.warn("Llamada AI falló con error transitorio (intento {}/{}): {}", attempt, maxAttempts,
						e.getMessage());
				if (attempt < maxAttempts) {
					try {
						Thread.sleep(backoffMs);
					} catch (InterruptedException ie) {
						Thread.currentThread().interrupt();
						throw new TransientAiException("Interrumpido durante reintentos al servicio AI", ie);
					}
					backoffMs *= 2;
				}
			}
		}
		throw lastException;
	}

	private List<QuestionAICode> updateSurveyWithCodedResponses(Workbook workbook, String codedResponses) {
		List<QuestionAICode> usedCodes = new ArrayList<QuestionAICode>();
		List<String> usedCodesAux = new ArrayList<String>();
		ObjectMapper objectMapper = new ObjectMapper();
		try {
			CodedResponse codedResponse = objectMapper.readValue(codedResponses.replace('`', ' '), CodedResponse.class);
			Sheet sheet = workbook.getSheetAt(0);
			Row headerRow = sheet.getRow(0);

			for (Question question : codedResponse.getQuestions()) {
				for (Coding coding : question.getCodings()) {
					String responseId = coding.getResponseId();
					Row dataRow = findRowByCaseId(sheet, responseId);
					if (dataRow == null) {
						logger.warn("No se encontró fila con CaseId: {}", responseId);
						continue;
					}

					int codeIndex = 0;
					for (AssignedCode assignedCode : coding.getCodes()) {
						codeIndex++;
						int codeColumnIndex = this.getOrCreateColumnIndex(headerRow,
								question.getQuestionId() + "-" + codeIndex + "-" + "CODIGO");

						int commentColumnIndex = this.getOrCreateColumnIndex(headerRow,
								question.getQuestionId() + "-" + codeIndex + "-" + "COMENTARIO");

						Cell codeCell = dataRow.createCell(codeColumnIndex);
						codeCell.setCellValue((assignedCode.getAssignedCode()));
						if (!usedCodesAux.contains(assignedCode.getAssignedCode()))
							usedCodesAux.add(assignedCode.getAssignedCode());

						Cell commentCell = dataRow.createCell(commentColumnIndex);
						commentCell.setCellValue(assignedCode.getComment());
					}
				}
			}
			for (String s : usedCodesAux) {
				QuestionAICode c = new QuestionAICode();
				c.setCode(s);
				usedCodes.add(c);

			}
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			Notification.show("Error al parsear la respuesta JSON.");
		}
		return usedCodes;
	}

	public static List<String> getColumnValues(Workbook workbook, String columnName) {
		List<String> values = new ArrayList<>();
		DataFormatter formatter = new DataFormatter();
		if (workbook != null) {
			Sheet sheet = workbook.getSheetAt(0); // primera hoja

			if (sheet == null) {
				return values;
			}

			Iterator<Row> rowIterator = sheet.iterator();

			if (!rowIterator.hasNext()) {
				return values;
			}

			// 👉 Leer header
			Row headerRow = rowIterator.next();
			int columnIndex = -1;

			for (Cell cell : headerRow) {
				String header = formatter.formatCellValue(cell).trim();
				if (columnName.equalsIgnoreCase(header)) {
					columnIndex = cell.getColumnIndex();
					break;
				}
			}

			if (columnIndex == -1) {
				throw new RuntimeException("Columna no encontrada: " + columnName);
			}

			// 👉 Leer valores
			while (rowIterator.hasNext()) {
				Row row = rowIterator.next();
				Cell cell = row.getCell(columnIndex);

				if (cell != null) {
					String value = formatter.formatCellValue(cell);
					values.add(value);
				} else {
					values.add(""); // o null si preferís
				}
			}
		}
		return values;
	}

	private Map<String, String> getColumnDataMapByRepsonseId(Workbook workbook, String columnName) {
		Map<String, String> data = new LinkedHashMap<>();
		if (workbook != null) {
			Sheet sheet = workbook.getSheetAt(0);
			int columnIndex = -1;
			int caseIdColumnIndex = -1;
			Row headerRow = sheet.getRow(0);
			for (Cell cell : headerRow) {
				String headerValue = cell.getStringCellValue();
				if (headerValue.equals(columnName)) {
					columnIndex = cell.getColumnIndex();
				}
				if (headerValue.equals("CaseId")) {
					caseIdColumnIndex = cell.getColumnIndex();
				}
			}

			if (columnIndex != -1) {
				for (int i = 1; i <= sheet.getLastRowNum(); i++) {
					Row row = sheet.getRow(i);
					if (row != null) {
						Cell cell = row.getCell(columnIndex);
						if (cell != null) {
							String value;
							if (cell.getCellType().equals(CellType.NUMERIC))
								value = Double.valueOf(cell.getNumericCellValue()).toString();
							else
								value = cell.getStringCellValue();

							// No se envían a codificar las respuestas vacías
							if (value == null || value.trim().isEmpty())
								continue;

							String key = null;
							if (caseIdColumnIndex != -1) {
								Cell caseIdCell = row.getCell(caseIdColumnIndex);
								if (caseIdCell != null) {
									if (caseIdCell.getCellType().equals(CellType.NUMERIC))
										key = String.valueOf((long) caseIdCell.getNumericCellValue());

									else
										key = caseIdCell.getStringCellValue();
								}
							}
							data.put(key, value);
						}
					}
				}
			}
		}
		return data;
	}

	private static Row findRowByCaseId(Sheet sheet, String caseId) {
		if (sheet == null || caseId == null) {
			return null;
		}
		Row headerRow = sheet.getRow(0);
		if (headerRow == null) {
			return null;
		}
		int caseIdColumnIndex = -1;
		for (Cell cell : headerRow) {
			if (cell.getCellType() == CellType.STRING && "CaseId".equalsIgnoreCase(cell.getStringCellValue().trim())) {
				caseIdColumnIndex = cell.getColumnIndex();
				break;
			}
		}
		if (caseIdColumnIndex == -1) {
			return null;
		}
		for (int i = 1; i <= sheet.getLastRowNum(); i++) {
			Row row = sheet.getRow(i);
			if (row == null) {
				continue;
			}
			Cell cell = row.getCell(caseIdColumnIndex);
			if (cell == null) {
				continue;
			}
			String value;
			if (cell.getCellType() == CellType.NUMERIC) {
				value = String.valueOf((long) cell.getNumericCellValue());
			} else {
				value = cell.getStringCellValue();
			}
			if (caseId.equals(value)) {
				return row;
			}
		}
		return null;
	}

	private static int getOrCreateColumnIndex(Row headerRow, String headerName) {

		// 1. Buscar si ya existe
		for (Cell cell : headerRow) {
			if (cell.getCellType() == CellType.STRING
					&& headerName.equalsIgnoreCase(cell.getStringCellValue().trim())) {
				return cell.getColumnIndex();
			}
		}

		// 2. No existe → crear al final
		int newColumnIndex = headerRow.getLastCellNum();
		if (newColumnIndex < 0) {
			newColumnIndex = 0; // fila vacía
		}

		Cell newCell = headerRow.createCell(newColumnIndex);
		newCell.setCellValue(headerName);

		return newColumnIndex;
	}

}
