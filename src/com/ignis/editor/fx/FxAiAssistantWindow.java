package com.ignis.editor.fx;

import com.ignis.editor.AIIntegration;
import com.ignis.editor.NvidiaProvider;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Janela do Assistente de IA da IDE IgnisEngine para programacao assistida
 * usando os modelos NVIDIA NIM ou Gemini configurados em Configuracoes.
 */
public class FxAiAssistantWindow extends Stage {

    private static final String SYSTEM_PROMPT =
            "Voce e um engenheiro especialista na IgnisEngine (motor Java 2D/EC). "
            + "Scripts de jogo estendem com.ignis.core.IgnisScript e compilam isoladamente "
            + "(coordenacao entre scripts usa sceneDispatcher.enqueue / onSceneSignal). "
            + "Responda em portugues, de forma objetiva, sem emojis e com blocos ```java``` quando gerar codigo.";

    private final AIIntegration ai;
    private final String scriptName;
    private final Supplier<String> scriptContentSupplier;
    private final Consumer<String> applyCodeCallback;

    private final List<NvidiaProvider.ChatMessage> history = new ArrayList<>();
    private final TextArea transcriptArea = new TextArea();
    private final TextArea promptArea = new TextArea();
    private final Label statusLabel = new Label("Pronto.");
    private ComboBox<String> providerBox;
    private ComboBox<String> modelBox;
    private CheckBox includeContextCheck;
    private Button sendBtn;
    private Button copyCodeBtn;
    private Button applyCodeBtn;
    private String lastResponseText = "";

    public FxAiAssistantWindow(Stage owner, File projectFolder) {
        this(owner, projectFolder, null, null, null);
    }

    public FxAiAssistantWindow(Stage owner,
                               File projectFolder,
                               String scriptName,
                               Supplier<String> scriptContentSupplier,
                               Consumer<String> applyCodeCallback) {
        this.ai = new AIIntegration(projectFolder);
        this.scriptName = scriptName;
        this.scriptContentSupplier = scriptContentSupplier;
        this.applyCodeCallback = applyCodeCallback;

        setTitle(scriptName != null && !scriptName.isEmpty()
                ? "Assistente IA - " + scriptName
                : "Assistente IA (NVIDIA NIM / Gemini)");
        initModality(Modality.NONE);
        if (owner != null) initOwner(owner);
        setWidth(820);
        setHeight(640);
        loadIcon();
        buildUI();
    }

    private void loadIcon() {
        try {
            File iconFile = new File("Icons/IconeIgnis.png");
            if (iconFile.exists()) {
                getIcons().add(new javafx.scene.image.Image(iconFile.toURI().toString()));
            }
        } catch (Exception ignore) { /* icone opcional */ }
    }

    private void buildUI() {
        BorderPane root = new BorderPane();
        root.setPadding(new Insets(10));
        root.getStyleClass().add("ignis-panel");

        // Cabecalho: provedor, modelo NVIDIA NIM e contexto
        providerBox = new ComboBox<>();
        providerBox.getItems().addAll("NVIDIA", "Gemini");
        String activeProv = EditorPrefs.getAiProvider();
        providerBox.setValue(providerBox.getItems().contains(activeProv) ? activeProv : "NVIDIA");

        modelBox = new ComboBox<>();
        modelBox.setEditable(true);
        for (NvidiaProvider.ModelInfo m : NvidiaProvider.CODING_MODELS) {
            modelBox.getItems().add(m.id);
        }
        String savedModel = EditorPrefs.getNvidiaModel();
        if (!modelBox.getItems().contains(savedModel)) {
            modelBox.getItems().add(0, savedModel);
        }
        modelBox.setValue(savedModel);
        modelBox.setPrefWidth(320);

        Runnable syncModelBox = () -> {
            boolean isNvidia = "NVIDIA".equals(providerBox.getValue());
            modelBox.setDisable(!isNvidia);
        };
        providerBox.valueProperty().addListener((o, a, b) -> {
            if (b != null) EditorPrefs.setAiProvider(b);
            syncModelBox.run();
        });
        modelBox.valueProperty().addListener((o, a, b) -> {
            if (b != null && !b.trim().isEmpty()) {
                EditorPrefs.setNvidiaModel(b.trim());
            }
        });
        syncModelBox.run();

        Button settingsBtn = new Button("Configuracoes...");
        settingsBtn.setOnAction(e -> new FxSettingsWindow(this, null).show());

        HBox topRow = new HBox(8,
                new Label("Provedor:"), providerBox,
                new Label("Modelo:"), modelBox,
                settingsBtn);
        topRow.setAlignment(Pos.CENTER_LEFT);

        // Acoes rapidas de programacao
        Button explainBtn = new Button("Explicar script");
        explainBtn.setOnAction(e -> sendQuickPrompt("Explique a arquitetura e o fluxo deste script em topicos objetivos."));
        Button reviewBtn = new Button("Revisar bugs / Otimizar");
        reviewBtn.setOnAction(e -> sendQuickPrompt("Revise este codigo procurando bugs, alocacoes por frame e oportunidades de otimizacao."));
        Button generateBtn = new Button("Gerar IgnisScript");
        generateBtn.setOnAction(e -> {
            promptArea.setText("Crie um IgnisScript completo em Java que ");
            promptArea.requestFocus();
            promptArea.positionCaret(promptArea.getText().length());
        });
        Button clearBtn = new Button("Limpar chat");
        clearBtn.setOnAction(e -> {
            history.clear();
            transcriptArea.clear();
            lastResponseText = "";
            updateCodeActionButtons();
            statusLabel.setText("Historico limpo.");
        });

        includeContextCheck = new CheckBox(scriptName != null
                ? "Incluir script '" + scriptName + "'"
                : "Incluir estrutura do projeto");
        includeContextCheck.setSelected(true);

        HBox quickRow = new HBox(8, explainBtn, reviewBtn, generateBtn, includeContextCheck, clearBtn);
        quickRow.setAlignment(Pos.CENTER_LEFT);

        VBox header = new VBox(8, topRow, quickRow, new Separator());
        header.setPadding(new Insets(0, 0, 8, 0));
        root.setTop(header);

        // Centro: area de chat
        transcriptArea.setEditable(false);
        transcriptArea.setWrapText(true);
        transcriptArea.setStyle("-fx-font-family: 'Consolas', 'Monospaced'; -fx-font-size: 13px;");
        root.setCenter(transcriptArea);

        // Rodape: prompt + acoes
        promptArea.setPromptText("Descreva a tarefa de programacao, erro ou refatoracao...");
        promptArea.setPrefRowCount(4);
        promptArea.setWrapText(true);

        sendBtn = new Button("Enviar");
        sendBtn.setDefaultButton(true);
        sendBtn.setOnAction(e -> sendCurrentPrompt());

        copyCodeBtn = new Button("Copiar codigo");
        copyCodeBtn.setDisable(true);
        copyCodeBtn.setOnAction(e -> copyLastCode());

        applyCodeBtn = new Button("Aplicar no editor");
        applyCodeBtn.setDisable(true);
        applyCodeBtn.setVisible(applyCodeCallback != null);
        applyCodeBtn.setManaged(applyCodeCallback != null);
        applyCodeBtn.setOnAction(e -> applyLastCode());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox actionRow = new HBox(8, statusLabel, spacer, copyCodeBtn, applyCodeBtn, sendBtn);
        actionRow.setAlignment(Pos.CENTER_LEFT);

        VBox bottom = new VBox(8, promptArea, actionRow);
        bottom.setPadding(new Insets(8, 0, 0, 0));
        root.setBottom(bottom);

        Scene scene = new Scene(root);
        FxTheme.apply(scene);
        setScene(scene);
    }

    private void sendQuickPrompt(String instruction) {
        promptArea.setText(instruction);
        sendCurrentPrompt();
    }

    private void sendCurrentPrompt() {
        String userPrompt = promptArea.getText() != null ? promptArea.getText().trim() : "";
        if (userPrompt.isEmpty()) return;

        String provider = providerBox.getValue();
        String model = modelBox.getEditor() != null ? modelBox.getEditor().getText().trim() : modelBox.getValue();
        if (model == null || model.isEmpty()) model = EditorPrefs.getNvidiaModel();

        StringBuilder fullUserMessage = new StringBuilder(userPrompt);
        if (includeContextCheck.isSelected()) {
            if (scriptContentSupplier != null) {
                String code = scriptContentSupplier.get();
                if (code != null && !code.isEmpty()) {
                    fullUserMessage.append("\n\nArquivo atual (")
                            .append(scriptName != null ? scriptName : "script")
                            .append(".java):\n```java\n")
                            .append(code)
                            .append("\n```");
                }
            } else {
                String structure = ai.getProjectStructure();
                if (structure != null && !structure.isEmpty()) {
                    fullUserMessage.append("\n\n").append(structure);
                }
            }
        }

        appendTranscript("Voce", userPrompt);
        promptArea.clear();
        history.add(new NvidiaProvider.ChatMessage("user", fullUserMessage.toString()));

        sendBtn.setDisable(true);
        statusLabel.setText("Consultando " + provider + " (" + ("NVIDIA".equals(provider) ? model : "Gemini") + ")...");

        final String finalProvider = provider;
        final String finalModel = model;
        final List<NvidiaProvider.ChatMessage> snapshot = new ArrayList<>(history);
        long startedAt = System.currentTimeMillis();

        Thread worker = new Thread(() -> {
            try {
                String reply = ai.callCodingAssistant(finalProvider, finalModel, SYSTEM_PROMPT, snapshot);
                long elapsed = System.currentTimeMillis() - startedAt;
                Platform.runLater(() -> {
                    history.add(new NvidiaProvider.ChatMessage("assistant", reply));
                    lastResponseText = reply;
                    appendTranscript(finalProvider, reply);
                    statusLabel.setText("Respondido em " + elapsed + " ms.");
                    sendBtn.setDisable(false);
                    updateCodeActionButtons();
                });
            } catch (Exception ex) {
                Platform.runLater(() -> {
                    statusLabel.setText("Erro: " + ex.getMessage());
                    sendBtn.setDisable(false);
                    Alert alert = new Alert(Alert.AlertType.ERROR, ex.getMessage());
                    alert.initOwner(this);
                    alert.showAndWait();
                });
            }
        }, "IgnisAiAssistantWorker");
        worker.setDaemon(true);
        worker.start();
    }

    private void appendTranscript(String author, String text) {
        if (transcriptArea.getLength() > 0) {
            transcriptArea.appendText("\n----------------------------------------\n");
        }
        transcriptArea.appendText("[" + author + "]\n" + text + "\n");
    }

    private void updateCodeActionButtons() {
        String code = extractJavaCode(lastResponseText);
        boolean hasCode = code != null && !code.isEmpty();
        copyCodeBtn.setDisable(!hasCode);
        applyCodeBtn.setDisable(!hasCode || applyCodeCallback == null);
    }

    private void copyLastCode() {
        String code = extractJavaCode(lastResponseText);
        if (code == null || code.isEmpty()) return;
        ClipboardContent cc = new ClipboardContent();
        cc.putString(code);
        Clipboard.getSystemClipboard().setContent(cc);
        statusLabel.setText("Codigo copiado para a area de transferencia.");
    }

    private void applyLastCode() {
        String code = extractJavaCode(lastResponseText);
        if (code == null || code.isEmpty() || applyCodeCallback == null) return;
        applyCodeCallback.accept(code);
        statusLabel.setText("Codigo aplicado no editor (salve e compile para testar).");
    }

    /** Extrai o maior bloco ```java ... ``` (ou ``` ... ```) de uma resposta em markdown. */
    public static String extractJavaCode(String text) {
        if (text == null || text.isEmpty()) return "";
        int bestStart = -1;
        int bestEnd = -1;
        int searchFrom = 0;
        while (true) {
            int fenceStart = text.indexOf("```", searchFrom);
            if (fenceStart < 0) break;
            int lineEnd = text.indexOf('\n', fenceStart + 3);
            if (lineEnd < 0) break;
            int fenceEnd = text.indexOf("```", lineEnd + 1);
            if (fenceEnd < 0) break;
            if ((fenceEnd - (lineEnd + 1)) > (bestEnd - bestStart)) {
                bestStart = lineEnd + 1;
                bestEnd = fenceEnd;
            }
            searchFrom = fenceEnd + 3;
        }
        if (bestStart >= 0 && bestEnd > bestStart) {
            return text.substring(bestStart, bestEnd).trim();
        }
        return "";
    }
}
