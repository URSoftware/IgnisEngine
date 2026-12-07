package com.ignis.core.ui;

import com.ignis.core.AssetResolver;
import com.ignis.core.IgnisLogger;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import org.json.JSONObject;

/**
 * UIButton - Botão clicável para interface do usuário.
 * 
 * Características:
 * - Texto centralizado
 * - Estados visuais (normal, hover, pressed, disabled)
 * - Callback de clique
 * - Estilização completa
 * 
 * Exemplo:
 * ```java
 * UIButton button = new UIButton("Jogar", 100, 100, 200, 50);
 * button.setBackgroundColor(new Color(70, 130, 180));
 * button.setOnClick(() -> startGame());
 * canvas.addChild(button);
 * ```
 */
public class UIButton extends UIComponent {

    // ==================== CAMPOS ====================
    
    private String text = "Button";
    
    /** Cores para diferentes estados */
    private Color normalColor = new Color(70, 70, 70);
    private Color hoverColor = new Color(90, 90, 90);
    private Color pressedColor = new Color(50, 50, 50);
    private Color disabledColor = new Color(50, 50, 50);
    private Color disabledTextColor = new Color(128, 128, 128);
    
    /** Texturas dedicadas por estado (opcional, suporta 9-slice) */
    private String normalImagePath;
    private String hoverImagePath;
    private String pressedImagePath;
    private String disabledImagePath;
    private transient BufferedImage normalImage;
    private transient BufferedImage hoverImage;
    private transient BufferedImage pressedImage;
    private transient BufferedImage disabledImage;
    private int sliceLeft = 0;
    private int sliceRight = 0;
    private int sliceTop = 0;
    private int sliceBottom = 0;

    /** Ícone opcional (caminho ou nome) */
    private String iconPath;
    private transient Image iconImage;
    private int iconSize = 20;
    private int iconPadding = 8;

    /**
     * Ação declarativa do botão, persistida na cena (ex.: "signal:abrir_menu",
     * "scene:Floresta"). Como {@code onClick} é transient e não sobrevive ao save,
     * um botão montado no editor guarda AQUI a intenção; um script de runtime lê
     * {@link #getActionData()} e conecta ao sistema do jogo (mesma filosofia do
     * CutscenePlayer, que reporta eventos em vez de acoplar a engine). O motor não
     * interpreta esta string sozinho.
     */
    private String actionData = "";
    
    // ==================== CONSTRUTORES ====================
    
    public UIButton() {
        super("Button");
        initDefaults();
    }
    
    public UIButton(String text) {
        super("Button");
        this.text = text;
        initDefaults();
    }
    
    public UIButton(String text, double x, double y, double width, double height) {
        super("Button", x, y, width, height);
        this.text = text;
        initDefaults();
    }
    
    private void initDefaults() {
        this.interactive = true;
        this.backgroundColor = normalColor;
        this.borderRadius = 5;
        this.borderWidth = 1;
        this.borderColor = new Color(100, 100, 100);
        this.textColor = Color.WHITE;
        this.fontSize = 14;
        this.fontStyle = Font.BOLD;
    }
    
    // ==================== RENDERIZAÇÃO ====================
    
    @Override
    public void render(Graphics2D g) {
        // Determinar cor baseada no estado
        Color bgColor;
        Color txtColor = textColor;
        BufferedImage stateImage;

        if (!enabled) {
            bgColor = disabledColor;
            txtColor = disabledTextColor;
            stateImage = firstNonNull(disabledImage, normalImage, null);
        } else if (pressed) {
            bgColor = pressedColor;
            stateImage = firstNonNull(pressedImage, hoverImage, normalImage);
        } else if (hovered || focused) {
            bgColor = hoverColor;
            stateImage = firstNonNull(hoverImage, normalImage, null);
        } else {
            bgColor = normalColor;
            stateImage = normalImage;
        }

        // Desenhar fundo (sprite dedicado quando configurado, senao retangulo colorido)
        if (stateImage != null) {
            if (sliceLeft > 0 || sliceRight > 0 || sliceTop > 0 || sliceBottom > 0) {
                UIImage.renderNineSlice(g, stateImage, (int) width, (int) height,
                        sliceLeft, sliceRight, sliceTop, sliceBottom);
            } else {
                g.drawImage(stateImage, 0, 0, (int) width, (int) height, null);
            }
        } else {
            g.setColor(bgColor);
            if (borderRadius > 0) {
                g.fillRoundRect(0, 0, (int) width, (int) height, borderRadius, borderRadius);
            } else {
                g.fillRect(0, 0, (int) width, (int) height);
            }
        }
        
        // Desenhar borda
        if (borderWidth > 0) {
            g.setColor(borderColor);
            g.setStroke(new BasicStroke(borderWidth));
            if (borderRadius > 0) {
                g.drawRoundRect(0, 0, (int) width - 1, (int) height - 1, borderRadius, borderRadius);
            } else {
                g.drawRect(0, 0, (int) width - 1, (int) height - 1);
            }
        }
        
        // Calcular posição do texto e ícone
        g.setColor(txtColor);
        g.setFont(getFont());
        FontMetrics fm = g.getFontMetrics();
        
        int textWidth = fm.stringWidth(text);
        int totalWidth = textWidth;
        int iconX = 0;
        
        // Se há ícone
        if (iconImage != null) {
            totalWidth += iconSize + iconPadding;
        }
        
        int innerLeft = Math.max(0, paddingLeft);
        int innerRight = Math.max(0, paddingRight);
        int innerWidth = (int) Math.max(1, width - innerLeft - innerRight);
        int startX = innerLeft + Math.max(0, (innerWidth - totalWidth) / 2);
        
        // Desenhar ícone
        if (iconImage != null) {
            int iconY = (int) ((height - iconSize) / 2);
            g.drawImage(iconImage, startX, iconY, iconSize, iconSize, null);
            startX += iconSize + iconPadding;
        }
        
        // Desenhar texto
        int textX = startX;
        int textY = (int) ((height + fm.getAscent() - fm.getDescent()) / 2);
        
        // Efeito de press (mover texto levemente para baixo)
        if (pressed) {
            textY += 1;
        }
        
        g.drawString(text, textX, textY);
    }
    
    // ==================== GETTERS E SETTERS ====================
    
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    
    public Color getNormalColor() { return normalColor; }
    public void setNormalColor(Color color) { this.normalColor = color; }
    
    public Color getHoverColor() { return hoverColor; }
    public void setHoverColor(Color color) { this.hoverColor = color; }
    
    public Color getPressedColor() { return pressedColor; }
    public void setPressedColor(Color color) { this.pressedColor = color; }
    
    public Color getDisabledColor() { return disabledColor; }
    public void setDisabledColor(Color color) { this.disabledColor = color; }
    
    public String getIconPath() { return iconPath; }
    public void setIconPath(String path) {
        this.iconPath = path;
        loadIcon();
    }

    public String getActionData() { return actionData; }
    public void setActionData(String actionData) { this.actionData = actionData != null ? actionData : ""; }

    /** Configura sprites dedicados para os estados normal, hover, pressed e disabled. */
    public void setImageStates(String normal, String hover, String pressed, String disabled) {
        this.normalImagePath = nonBlankOrNull(normal);
        this.hoverImagePath = nonBlankOrNull(hover);
        this.pressedImagePath = nonBlankOrNull(pressed);
        this.disabledImagePath = nonBlankOrNull(disabled);
        this.normalImage = loadStateImage(normalImagePath);
        this.hoverImage = loadStateImage(hoverImagePath);
        this.pressedImage = loadStateImage(pressedImagePath);
        this.disabledImage = loadStateImage(disabledImagePath);
    }

    /** Define margens do 9-slice para renderizacao das texturas de estado. */
    public void setNineSlice(int left, int right, int top, int bottom) {
        this.sliceLeft = Math.max(0, left);
        this.sliceRight = Math.max(0, right);
        this.sliceTop = Math.max(0, top);
        this.sliceBottom = Math.max(0, bottom);
    }

    public String getNormalImagePath() { return normalImagePath; }
    public String getHoverImagePath() { return hoverImagePath; }
    public String getPressedImagePath() { return pressedImagePath; }
    public String getDisabledImagePath() { return disabledImagePath; }

    private static String nonBlankOrNull(String path) {
        return (path != null && !path.isBlank()) ? path : null;
    }

    private static BufferedImage firstNonNull(BufferedImage a, BufferedImage b, BufferedImage c) {
        if (a != null) return a;
        if (b != null) return b;
        return c;
    }

    private static BufferedImage loadStateImage(String path) {
        if (path == null) return null;
        try {
            File file = AssetResolver.resolve(path);
            if (file == null || !file.exists()) {
                IgnisLogger.warn("[UIButton] Textura nao encontrada: " + path);
                return null;
            }
            return ImageIO.read(file);
        } catch (Exception e) {
            IgnisLogger.error("[UIButton] Erro ao carregar textura de botao: " + e.getMessage());
            return null;
        }
    }
    
    /**
     * Define o esquema de cores do botão.
     * @param normal Cor normal
     * @param hover Cor ao passar o mouse
     * @param pressed Cor ao clicar
     */
    public void setColorScheme(Color normal, Color hover, Color pressed) {
        this.normalColor = normal;
        this.hoverColor = hover;
        this.pressedColor = pressed;
    }
    
    /**
     * Aplica um estilo predefinido.
     * @param style Nome do estilo ("primary", "secondary", "success", "danger", "warning")
     */
    public void applyStyle(String style) {
        switch (style.toLowerCase()) {
            case "primary":
                setColorScheme(
                    new Color(0, 120, 215),
                    new Color(30, 140, 235),
                    new Color(0, 90, 180)
                );
                break;
            case "secondary":
                setColorScheme(
                    new Color(108, 117, 125),
                    new Color(128, 137, 145),
                    new Color(88, 97, 105)
                );
                break;
            case "success":
                setColorScheme(
                    new Color(40, 167, 69),
                    new Color(60, 187, 89),
                    new Color(30, 147, 59)
                );
                break;
            case "danger":
                setColorScheme(
                    new Color(220, 53, 69),
                    new Color(240, 73, 89),
                    new Color(200, 43, 59)
                );
                break;
            case "warning":
                setColorScheme(
                    new Color(255, 193, 7),
                    new Color(255, 213, 57),
                    new Color(225, 163, 0)
                );
                textColor = Color.BLACK;
                break;
            case "dark":
                setColorScheme(
                    new Color(52, 58, 64),
                    new Color(72, 78, 84),
                    new Color(42, 48, 54)
                );
                break;
        }
    }
    
    private void loadIcon() {
        if (iconPath == null || iconPath.isEmpty()) {
            iconImage = null;
            return;
        }
        try {
            // Via AssetResolver, como UIImage e os sprites: com new File(iconPath) um
            // caminho relativo ("assets/sprites/x.png") resolvia contra o diretorio de
            // trabalho do processo em vez da pasta do projeto, e o icone sumia — o
            // catch abaixo transformava isso numa linha de log facil de nao ver.
            java.io.File file = com.ignis.core.AssetResolver.resolve(iconPath);
            if (file == null || !file.exists()) {
                IgnisLogger.warn("[UIButton] Icone nao encontrado: " + iconPath);
                iconImage = null;
                return;
            }
            iconImage = javax.imageio.ImageIO.read(file);
        } catch (Exception e) {
            IgnisLogger.error("[UIButton] Erro ao carregar ícone: " + e.getMessage());
            iconImage = null;
        }
    }
    
    @Override
    public String getType() {
        return "Button";
    }
    
    // ==================== SERIALIZAÇÃO ====================
    
    @Override
    public JSONObject toJSON() {
        JSONObject json = super.toJSON();
        json.put("text", text);
        json.put("normalColor", colorToHex(normalColor));
        json.put("hoverColor", colorToHex(hoverColor));
        json.put("pressedColor", colorToHex(pressedColor));
        json.put("disabledColor", colorToHex(disabledColor));
        if (iconPath != null) json.put("iconPath", iconPath);
        json.put("iconSize", iconSize);
        if (actionData != null && !actionData.isEmpty()) json.put("actionData", actionData);
        if (normalImagePath != null) json.put("normalImagePath", normalImagePath);
        if (hoverImagePath != null) json.put("hoverImagePath", hoverImagePath);
        if (pressedImagePath != null) json.put("pressedImagePath", pressedImagePath);
        if (disabledImagePath != null) json.put("disabledImagePath", disabledImagePath);
        if (sliceLeft > 0 || sliceRight > 0 || sliceTop > 0 || sliceBottom > 0) {
            json.put("sliceLeft", sliceLeft);
            json.put("sliceRight", sliceRight);
            json.put("sliceTop", sliceTop);
            json.put("sliceBottom", sliceBottom);
        }
        return json;
    }
    
    /**
     * Cria um UIButton a partir de JSON.
     */
    public static UIButton fromJSON(JSONObject json) {
        UIButton button = new UIButton();
        button.loadFromJSON(json);
        button.text = json.optString("text", "Button");
        button.normalColor = hexToColor(json.optString("normalColor", "#464646"));
        button.hoverColor = hexToColor(json.optString("hoverColor", "#5A5A5A"));
        button.pressedColor = hexToColor(json.optString("pressedColor", "#323232"));
        button.disabledColor = hexToColor(json.optString("disabledColor", "#323232"));
        button.iconPath = json.optString("iconPath", null);
        button.iconSize = json.optInt("iconSize", 20);
        button.actionData = json.optString("actionData", "");
        button.setNineSlice(
                json.optInt("sliceLeft", 0),
                json.optInt("sliceRight", 0),
                json.optInt("sliceTop", 0),
                json.optInt("sliceBottom", 0));
        String nImg = json.optString("normalImagePath", "");
        String hImg = json.optString("hoverImagePath", "");
        String pImg = json.optString("pressedImagePath", "");
        String dImg = json.optString("disabledImagePath", "");
        if (!nImg.isEmpty() || !hImg.isEmpty() || !pImg.isEmpty() || !dImg.isEmpty()) {
            button.setImageStates(nImg, hImg, pImg, dImg);
        }
        if (button.iconPath != null) button.loadIcon();
        return button;
    }
}
