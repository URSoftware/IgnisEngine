package com.ignis.core;

import org.json.JSONObject;

import java.io.*;
import java.util.zip.*;

/**
 * Central IO class for the .ignis format
 * 
 * Project storage structure:
 * 
 * projects/               <- Root folder where all projects are stored
 *   [ProjectName]/        <- Main project folder
 *     [ProjectName].ignis <- Project file (ZIP containing metadata)
 *     project/            <- Folder where the developed GAME is stored
 *       assets/           <- Game resources
 *         sprites/        <- Sprite images and spritesheets
 *         sounds/         <- Sound effects (SFX)
 *         music/          <- Background music (BGM)
 *         fonts/          <- Custom fonts
 *         tilemaps/       <- Tilemaps and tilesets
 *         ui/             <- Interface elements
 *         animations/     <- Animation files
 *       scripts/          <- User scripts (behaviors, AI)
 *       scenes/           <- Game scenes
 *       prefabs/          <- Reusable prefabricated objects
 *       data/             <- Game data (configs, dialogs, saves)
 * 
 * The .ignis file is technically a ZIP containing:
 * - project.json (project information and settings)
 * - scenes/ (.scene.json scene files)
 * - assets/ (reference to used assets)
 */
public class IgnisProjectIO {

    private static final String PROJECT_FILE = "project.json";
    private static final String SCENES_DIR = "scenes/";
    private static final String ASSETS_DIR = "assets/";

    // Name of the folder where the developed game is stored
    public static final String PROJECT_FOLDER_NAME = "project";

    // Root folder where all projects are stored
    public static final String PROJECTS_ROOT_FOLDER = "projects";

    // Raiz de projetos alternativa. So os testes usam: a raiz real vem de user.dir, e
    // sem isto um teste de save gravaria dentro do projects/ do proprio repositorio.
    private static File projectsRootOverride;

    /** Aponta a raiz de projetos para uma pasta temporaria (uso exclusivo de teste). */
    static void setProjectsRootFolderForTest(File folder) {
        projectsRootOverride = folder;
    }

    /**
     * Returns the root folder where all projects are stored
     */
    public static File getProjectsRootFolder() {
        File projectsFolder = projectsRootOverride != null
                ? projectsRootOverride
                : new File(new File(System.getProperty("user.dir")), PROJECTS_ROOT_FOLDER);
        if (!projectsFolder.exists()) {
            projectsFolder.mkdirs();
        }
        return projectsFolder;
    }

    /**
         * Saves a project in .ignis format
         * 
         * @param project   The project to be saved
         * @param ignisFile The destination .ignis file
         * @throws IOException In case of IO error
         */
        public static void save(Project project, File ignisFile) throws IOException {
            save(project, ignisFile, false);
        }

        static void save(Project project, File ignisFile, boolean syncIdeConfig) throws IOException {
            // If the file is being saved outside the projects folder, move it there
            File projectsRoot = getProjectsRootFolder();
            String projectName = ignisFile.getName().replace(".ignis", "");

            // Create project folder inside projects/
            File projectMainFolder = new File(projectsRoot, projectName);
            if (!projectMainFolder.exists()) {
                projectMainFolder.mkdirs();
            }

            // Create "project" folder inside the project folder
            File projectFolder = new File(projectMainFolder, PROJECT_FOLDER_NAME);
            ensureProjectFolderStructure(projectFolder, syncIdeConfig);

            // Relative asset paths in scenes resolve against this folder
            AssetResolver.setProjectFolder(projectFolder);

            // The .ignis file goes into the project folder
            File actualIgnisFile = new File(projectMainFolder, projectName + ".ignis");

            // GRAVACAO ATOMICA: escreve num temporario e so troca o .ignis real no
            // fim, com tudo serializado e o ZIP fechado.
            //
            // Antes, o ZipOutputStream abria o .ignis REAL direto — e new
            // FileOutputStream trunca o arquivo na hora. Qualquer excecao durante a
            // serializacao (um toJSON que falha, disco cheio, a maquina desligando)
            // destruia o projeto: sobrava um zip vazio no lugar dele. Foi o que
            // aconteceu em 16/07/2026 — um NoClassDefFoundError no auto-save trocou um
            // projeto de 3,5 MB por 140 bytes. O save nunca pode destruir o estado
            // anterior antes de saber que o novo esta inteiro.
            // Cada tentativa usa seu proprio temporario. Auto-save, save explicito e
            // restart podem se encostar; um nome fixo fazia uma tentativa mover/apagar
            // o arquivo ainda usado pela outra, especialmente sob OneDrive.
            File tempFile = java.nio.file.Files.createTempFile(
                    projectMainFolder.toPath(), projectName + ".", ".ignis.tmp").toFile();
            try {
                try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tempFile), 65536))) {
                    zos.setLevel(Deflater.BEST_SPEED);

                    // 1. Save project.json
                    ZipEntry projectEntry = new ZipEntry(PROJECT_FILE);
                    zos.putNextEntry(projectEntry);
                    byte[] projectBytes = project.toJSON().toString(2).getBytes("UTF-8");
                    zos.write(projectBytes);
                    zos.closeEntry();

                    // 2. Save ALL scenes
                    for (Scene scene : project.getScenes()) {
                        String sceneFileName = SCENES_DIR + scene.getSceneName() + ".scene.json";
                        ZipEntry sceneEntry = new ZipEntry(sceneFileName);
                        zos.putNextEntry(sceneEntry);
                        byte[] sceneBytes = scene.toJSON().toString(2).getBytes("UTF-8");
                        zos.write(sceneBytes);
                        zos.closeEntry();
                    }

                    // 3. Copiar a pasta de assets do projeto para dentro do ZIP.
                    // Assets vivem em projectFolder/assets/ (sprites, sounds, music, etc.);
                    // sem isto o .ignis/jogo exportado saía sem os recursos.
                    File assetsFolder = new File(projectFolder, "assets");
                    copyAssetsToZip(zos, assetsFolder, ASSETS_DIR);
                }

                replaceWithTemp(tempFile, actualIgnisFile);

            } catch (IOException | RuntimeException | Error failure) {
                // O projeto no disco continua sendo o de antes: so o temporario cai.
                tempFile.delete();
                throw failure;
            }

            // Update file reference in project (use actual file in projects folder)
            project.setProjectFile(actualIgnisFile);

            com.ignis.core.IgnisLogger.info("Projeto salvo em: " + actualIgnisFile.getName());
        }

    /**
     * Troca o arquivo final pelo temporario ja gravado por inteiro.
     *
     * <p>Tenta primeiro a substituicao atomica; se o sistema de arquivos nao suportar
     * (acontece no Windows quando algo mantem o alvo aberto), cai para a troca comum,
     * que ainda e muito melhor do que ter truncado o original la atras.</p>
     */
    private static void replaceWithTemp(File tempFile, File target) throws IOException {
        IOException lastFailure = null;
        final int attempts = 5;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                java.nio.file.Files.move(tempFile.toPath(), target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                return;
            } catch (IOException atomicFailure) {
                lastFailure = atomicFailure;
                // OneDrive/antivirus podem recusar ATOMIC_MOVE mesmo quando o volume o
                // anuncia como suportado. Tenta a troca comum antes de aguardar.
                try {
                    java.nio.file.Files.move(tempFile.toPath(), target.toPath(),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    return;
                } catch (IOException regularFailure) {
                    lastFailure = regularFailure;
                }
            }

            // Se o move ocorreu mas o provedor reportou erro ao finalizar metadados,
            // o alvo valido ja existe e nao ha mais temporario para repetir.
            if (!tempFile.exists() && target.isFile()) return;
            if (attempt < attempts) {
                try {
                    Thread.sleep(50L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Save interrompido ao aguardar o arquivo do projeto", interrupted);
                }
            }
        }
        throw new IOException("Falha ao substituir o projeto apos " + attempts
                + " tentativas: " + target.getAbsolutePath(), lastFailure);
    }

    /**
     * Copia recursivamente o conteudo de {@code dir} para dentro do ZIP sob o prefixo
     * {@code zipPrefix} (ex.: {@code assets/}). Sempre grava a entrada de diretorio do
     * prefixo, mesmo que a pasta nao exista ou esteja vazia, para preservar a estrutura.
     */
    static void copyAssetsToZip(ZipOutputStream zos, File dir, String zipPrefix) throws IOException {
        // Entrada do diretorio (mantem a estrutura no ZIP).
        zos.putNextEntry(new ZipEntry(zipPrefix));
        zos.closeEntry();
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        byte[] buffer = new byte[16384];
        for (File child : children) {
            String childPath = zipPrefix + child.getName();
            if (child.isDirectory()) {
                copyAssetsToZip(zos, child, childPath + "/");
            } else if (isAlreadyCompressedAsset(child.getName())) {
                writeStoredEntry(zos, child, childPath, buffer);
            } else {
                zos.putNextEntry(new ZipEntry(childPath));
                try (FileInputStream fis = new FileInputStream(child)) {
                    int read;
                    while ((read = fis.read(buffer)) != -1) {
                        zos.write(buffer, 0, read);
                    }
                }
                zos.closeEntry();
            }
        }
    }

    private static boolean isAlreadyCompressedAsset(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") || lower.endsWith(".ogg") || lower.endsWith(".mp3")
                || lower.endsWith(".zip") || lower.endsWith(".jar");
    }

    private static void writeStoredEntry(ZipOutputStream zos, File file, String entryPath, byte[] buffer)
            throws IOException {
        CRC32 crc = new CRC32();
        long size = 0;
        try (FileInputStream fis = new FileInputStream(file)) {
            int read;
            while ((read = fis.read(buffer)) != -1) {
                crc.update(buffer, 0, read);
                size += read;
            }
        }
        ZipEntry entry = new ZipEntry(entryPath);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(size);
        entry.setCompressedSize(size);
        entry.setCrc(crc.getValue());
        zos.putNextEntry(entry);
        try (FileInputStream fis = new FileInputStream(file)) {
            int read;
            while ((read = fis.read(buffer)) != -1) {
                zos.write(buffer, 0, read);
            }
        }
        zos.closeEntry();
    }

    /**
     * Returns the "project" folder associated with the .ignis file
     * Structure: projects/[projectName]/project/
     */
    public static File getProjectFolder(File ignisFile) {
        // The .ignis file should be at projects/[projectName]/[projectName].ignis
        // The project folder is at projects/[projectName]/project/
        File projectMainFolder = ignisFile.getParentFile();
        return new File(projectMainFolder, PROJECT_FOLDER_NAME);
    }

    /**
     * Returns the main project folder (where the .ignis and project folder are)
     */
    public static File getProjectMainFolder(File ignisFile) {
        return ignisFile.getParentFile();
    }

    /**
     * Creates the project folder structure if it doesn't exist.
     * This structure contains all resources of the developed game:
     * 
     * project/
     *   assets/
     *     sprites/    - Sprite images and spritesheets
     *     sounds/     - Sound effects (SFX)
     *     music/      - Background music (BGM)
     *     fonts/      - Custom fonts
     *     tilemaps/   - Tile maps and tilesets
     *     ui/         - Interface elements (buttons, icons, etc.)
     *     animations/ - Animation files
     *   scripts/      - User scripts (behaviors, AI, etc.)
     *   scenes/       - Game scenes
     *   prefabs/      - Reusable prefabricated objects
     *   data/         - Game data (configs, saves, dialogs, etc.)
     */
    public static void ensureProjectFolderStructure(File projectFolder) {
        ensureProjectFolderStructure(projectFolder, true);
    }

    private static void ensureProjectFolderStructure(File projectFolder, boolean syncIdeConfig) {
        if (!projectFolder.exists()) {
            projectFolder.mkdirs();
        }

        // Create standard subfolders for a complete game project
        String[] subfolders = {
                "assets",
                "assets/sprites",    // Sprites and spritesheets
                "assets/sounds",     // Sound effects (SFX)
                "assets/music",      // Background music (BGM)
                "assets/fonts",      // Custom fonts
                "assets/tilemaps",   // Tilemaps and tilesets
                "assets/ui",         // UI elements
                "assets/animations", // Animation files
                "scripts",           // User scripts
                "scenes",            // Game scenes
                "prefabs",           // Prefabricated objects
                "data",              // Game data (configs, dialogs, etc.)
                ".vscode"            // VSCode configurations
        };
        for (String subfolder : subfolders) {
            File folder = new File(projectFolder, subfolder);
            if (!folder.exists()) {
                folder.mkdirs();
            }
        }
        File libsDir = new File(projectFolder, "libs");
        File vscodeDir = new File(projectFolder, ".vscode");
        if (syncIdeConfig || !libsDir.exists() || !vscodeDir.exists()) {
            setupIdeConfig(projectFolder);
        }
    }

    /**
     * Generates and syncs self-contained IDE configurations (.vscode, .classpath, .project, pom.xml)
     * and exports the latest ignis-engine-api.jar into project/libs/.
     */
    public static void setupIdeConfig(File projectFolder) {
        if (projectFolder == null || !projectFolder.exists()) return;

        File libsFolder = new File(projectFolder, "libs");
        if (!libsFolder.exists()) {
            libsFolder.mkdirs();
        }

        try {
            String enginePath = new File(".").getAbsolutePath().replace("\\", "/");
            if (enginePath.endsWith("/.")) {
                enginePath = enginePath.substring(0, enginePath.length() - 2);
            }
            
            File classesDir = new File(enginePath, "target/classes");
            File reposDir = new File(enginePath, "libs/repository");
            File apiJarTarget = new File(enginePath, "target/ignis-engine-api.jar");
            if (classesDir.exists() && classesDir.isDirectory()) {
                packFolderToJar(classesDir, apiJarTarget, reposDir);
            }

            // Copia o ignis-engine-api.jar e todas as libs do repositório (ex: FXEvents) para project/libs/
            File localApiJar = new File(libsFolder, "ignis-engine-api.jar");
            if (apiJarTarget.exists()) {
                copyFileIfChanged(apiJarTarget, localApiJar);
            }

            if (reposDir.exists() && reposDir.isDirectory()) {
                try (java.util.stream.Stream<java.nio.file.Path> stream = java.nio.file.Files.walk(reposDir.toPath())) {
                    stream.filter(java.nio.file.Files::isRegularFile)
                          .filter(p -> p.toString().endsWith(".jar"))
                          .forEach(p -> {
                              try {
                                  File dest = new File(libsFolder, p.getFileName().toString());
                                  copyFileIfChanged(p.toFile(), dest);
                              } catch (Exception ignore) {}
                          });
                }
            }

            // 1. VSCode configurations
            File vscodeDir = new File(projectFolder, ".vscode");
            if (!vscodeDir.exists()) vscodeDir.mkdirs();
            File vscodeSettings = new File(vscodeDir, "settings.json");
            String settingsContent = "{\n" +
                    "    \"java.project.referencedLibraries\": [\n" +
                    "        \"libs/*.jar\",\n" +
                    "        \"libs/**/*.jar\"\n" +
                    "    ]\n" +
                    "}";
            writeGeneratedFileIfMissing(vscodeSettings, settingsContent);

            // 2. Eclipse .project file
            File eclipseProjectFile = new File(projectFolder, ".project");
            String projectContent = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                    "<projectDescription>\n" +
                    "\t<name>" + projectFolder.getName() + "</name>\n" +
                    "\t<comment></comment>\n" +
                    "\t<projects>\n" +
                    "\t</projects>\n" +
                    "\t<buildSpec>\n" +
                    "\t\t<buildCommand>\n" +
                    "\t\t\t<name>org.eclipse.jdt.core.javabuilder</name>\n" +
                    "\t\t\t<arguments>\n" +
                    "\t\t\t</arguments>\n" +
                    "\t\t</buildCommand>\n" +
                    "\t</buildSpec>\n" +
                    "\t<natures>\n" +
                    "\t\t<nature>org.eclipse.jdt.core.javanature</nature>\n" +
                    "\t</natures>\n" +
                    "</projectDescription>\n";
            writeGeneratedFileIfMissing(eclipseProjectFile, projectContent);

            // 3. Eclipse / VSCode Java extension .classpath file
            File eclipseClasspathFile = new File(projectFolder, ".classpath");
            StringBuilder classpathBuilder = new StringBuilder();
            classpathBuilder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
            classpathBuilder.append("<classpath>\n");
            classpathBuilder.append("\t<classpathentry kind=\"src\" path=\"scripts\"/>\n");
            classpathBuilder.append("\t<classpathentry kind=\"con\" path=\"org.eclipse.jdt.launching.JRE_CONTAINER\"/>\n");
            
            File[] jars = libsFolder.listFiles((dir, name) -> name.endsWith(".jar"));
            if (jars != null) {
                for (File jar : jars) {
                    classpathBuilder.append("\t<classpathentry kind=\"lib\" path=\"libs/").append(jar.getName()).append("\"/>\n");
                }
            }
            
            classpathBuilder.append("\t<classpathentry kind=\"output\" path=\"bin\"/>\n");
            classpathBuilder.append("</classpath>\n");
            writeGeneratedFileIfMissing(eclipseClasspathFile, classpathBuilder.toString());

            // 4. Maven pom.xml for IntelliJ IDEA and other Maven-capable IDEs
            File pomFile = new File(projectFolder, "pom.xml");
            if (!pomFile.exists()) {
                StringBuilder pomBuilder = new StringBuilder();
                pomBuilder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
                pomBuilder.append("<project xmlns=\"http://maven.apache.org/POM/4.0.0\"\n");
                pomBuilder.append("         xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n");
                pomBuilder.append("         xsi:schemaLocation=\"http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd\">\n");
                pomBuilder.append("    <modelVersion>4.0.0</modelVersion>\n");
                pomBuilder.append("    <groupId>com.ignis.project</groupId>\n");
                pomBuilder.append("    <artifactId>").append(projectFolder.getName().toLowerCase().replaceAll("[^a-z0-9_-]", "-")).append("-scripts</artifactId>\n");
                pomBuilder.append("    <version>1.0.0</version>\n");
                pomBuilder.append("    <properties>\n");
                pomBuilder.append("        <maven.compiler.source>17</maven.compiler.source>\n");
                pomBuilder.append("        <maven.compiler.target>17</maven.compiler.target>\n");
                pomBuilder.append("    </properties>\n");
                pomBuilder.append("    <dependencies>\n");

                if (jars != null) {
                    int idx = 1;
                    for (File jar : jars) {
                        String artId = jar.getName().replace(".jar", "").toLowerCase().replaceAll("[^a-z0-9_-]", "-");
                        pomBuilder.append("        <dependency>\n");
                        pomBuilder.append("            <groupId>com.ignis.lib</groupId>\n");
                        pomBuilder.append("            <artifactId>").append(artId).append("</artifactId>\n");
                        pomBuilder.append("            <version>1.0.0</version>\n");
                        pomBuilder.append("            <scope>system</scope>\n");
                        pomBuilder.append("            <systemPath>${project.basedir}/libs/").append(jar.getName()).append("</systemPath>\n");
                        pomBuilder.append("        </dependency>\n");
                    }
                }

                pomBuilder.append("    </dependencies>\n");
                pomBuilder.append("</project>\n");
                writeGeneratedFileIfMissing(pomFile, pomBuilder.toString());
            }

        } catch (Exception e) {
            IgnisLogger.error("Failed to generate IDE configuration files: " + e.getMessage());
        }
    }

    private static void writeGeneratedFileIfMissing(File target, String content) throws IOException {
        if (target.exists()) return;
        try {
            java.nio.file.Files.writeString(target.toPath(), content,
                    java.nio.file.StandardOpenOption.CREATE_NEW);
        } catch (java.nio.file.FileAlreadyExistsException concurrentCreator) {
            // Outra tentativa de save/configuracao venceu a corrida. O arquivo
            // existente e deliberadamente preservado.
        }
    }

    private static void copyFileIfChanged(File source, File target) throws IOException {
        if (target.isFile()
                && source.length() == target.length()
                && java.nio.file.Files.mismatch(source.toPath(), target.toPath()) == -1L) {
            return;
        }
        File parent = target.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File temporary = java.nio.file.Files.createTempFile(
                parent.toPath(), target.getName() + ".", ".tmp").toFile();
        try {
            java.nio.file.Files.copy(source.toPath(), temporary.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            replaceWithTemp(temporary, target);
        } finally {
            temporary.delete();
        }
    }

    private static void packFolderToJar(File sourceFolder, File targetJar, File reposFolder) throws IOException {
        if (!sourceFolder.exists()) return;
        if (targetJar.getParentFile() != null && !targetJar.getParentFile().exists()) {
            targetJar.getParentFile().mkdirs();
        }
        if (targetJar.exists() && !hasNewerFiles(sourceFolder, targetJar.lastModified())) {
            return;
        }
        try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(targetJar))) {
            java.util.Set<String> addedEntries = new java.util.HashSet<>();
            packFolderToJarRecursively(sourceFolder, sourceFolder, zos, addedEntries);

            if (reposFolder != null && reposFolder.exists() && reposFolder.isDirectory()) {
                try (java.util.stream.Stream<java.nio.file.Path> stream = java.nio.file.Files.walk(reposFolder.toPath())) {
                    stream.filter(java.nio.file.Files::isRegularFile)
                          .filter(p -> p.toString().endsWith(".jar"))
                          .forEach(p -> mergeJarIntoZip(p.toFile(), zos, addedEntries));
                }
            }
        }
    }

    private static void mergeJarIntoZip(File jarFile, java.util.zip.ZipOutputStream zos, java.util.Set<String> addedEntries) {
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(new java.io.FileInputStream(jarFile))) {
            java.util.zip.ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory() || name.startsWith("META-INF/") || addedEntries.contains(name)) {
                    continue;
                }
                addedEntries.add(name);
                zos.putNextEntry(new java.util.zip.ZipEntry(name));
                int len;
                while ((len = zis.read(buffer)) > 0) {
                    zos.write(buffer, 0, len);
                }
                zos.closeEntry();
            }
        } catch (Exception ignore) {
        }
    }

    private static boolean hasNewerFiles(File folder, long timeBound) {
        File[] files = folder.listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (f.isDirectory()) {
                if (hasNewerFiles(f, timeBound)) return true;
            } else if (f.lastModified() > timeBound) {
                return true;
            }
        }
        return false;
    }

    private static void packFolderToJarRecursively(File rootFolder, File currentFolder, java.util.zip.ZipOutputStream zos, java.util.Set<String> addedEntries) throws IOException {
        File[] files = currentFolder.listFiles();
        if (files == null) return;
        
        for (File file : files) {
            if (file.isDirectory()) {
                packFolderToJarRecursively(rootFolder, file, zos, addedEntries);
            } else {
                String entryName = rootFolder.toPath().relativize(file.toPath()).toString().replace("\\", "/");
                if (addedEntries.contains(entryName)) continue;
                addedEntries.add(entryName);
                java.util.zip.ZipEntry ze = new java.util.zip.ZipEntry(entryName);
                zos.putNextEntry(ze);
                java.nio.file.Files.copy(file.toPath(), zos);
                zos.closeEntry();
            }
        }
    }

    /**
         * Loads a project from .ignis format
         * 
         * @param ignisFile The .ignis file to be loaded
         * @param game      Reference to Game for entities
         * @return The loaded project
         * @throws IOException In case of IO error
         */
        public static Project load(File ignisFile, Game game) throws IOException {
            Project project = new Project();
            project.setProjectFile(ignisFile);
            project.clearScenes();

            // Must be set before parsing scenes: entities load their sprites
            // immediately, resolving relative paths against the project folder
            AssetResolver.setProjectFolder(getProjectFolder(ignisFile));

            // Extract and read the ZIP
            try (ZipInputStream zis = new ZipInputStream(new FileInputStream(ignisFile))) {
                ZipEntry entry;

                while ((entry = zis.getNextEntry()) != null) {
                    String entryName = entry.getName();

                    if (entryName.equals(PROJECT_FILE)) {
                        // Read project.json
                        String json = readZipEntry(zis);
                        JSONObject projectJson = new JSONObject(json);

                        // Validate engine version
                        String fileVersion = projectJson.getString("engineVersion");
                        if (!isVersionCompatible(fileVersion)) {
                            IgnisLogger.error("Warning: File version (" + fileVersion +
                                    ") may not be compatible with the current engine (" + Project.ENGINE_VERSION + ")");
                        }

                        project.setProjectName(projectJson.getString("projectName"));
                        project.setMainScene(projectJson.getString("mainScene"));

                    } else if (entryName.startsWith(SCENES_DIR) && entryName.endsWith(".scene.json")) {
                        // Read scene
                        String json = readZipEntry(zis);
                        JSONObject sceneJson = new JSONObject(json);
                        Scene scene = Scene.fromJSON(sceneJson, game);
                        project.addScene(scene);
                    }

                    zis.closeEntry();
                }
            }

            // Set current scene to main scene or first scene
            Scene mainScene = project.getSceneByName(project.getMainScene());
            if (mainScene != null) {
                project.setCurrentScene(mainScene);
            } else if (!project.getScenes().isEmpty()) {
                project.setCurrentScene(project.getScenes().get(0));
            }

            com.ignis.core.IgnisLogger.info("Projeto carregado: " + project.getProjectName() + " (" + project.getScenes().size() + " cenas)");
            return project;
        }

    /**
     * Reads the content of a ZIP entry as String
     */
    private static String readZipEntry(ZipInputStream zis) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int len;
        while ((len = zis.read(buffer)) > 0) {
            baos.write(buffer, 0, len);
        }
        return baos.toString("UTF-8");
    }

    /**
     * Checks if the file version is compatible with the current engine
     */
    private static boolean isVersionCompatible(String fileVersion) {
        // For now, accepts any version 0.x.x
        return fileVersion.startsWith("0.");
    }

    /**
     * Creates a new project with standard structure
     * 
     * @param projectName Project name
     * @return New empty project
     */
    public static Project createNew(String projectName) {
        Project project = new Project(projectName);
        project.setCurrentScene(new Scene("MainScene"));
        return project;
    }

    /**
     * Exports assets from a project to a directory
     * 
     * @param ignisFile The .ignis file
     * @param outputDir Output directory
     * @throws IOException In case of IO error
     */
    public static void extractAssets(File ignisFile, File outputDir) throws IOException {
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(ignisFile))) {
            ZipEntry entry;

            while ((entry = zis.getNextEntry()) != null) {
                if (entry.getName().startsWith(ASSETS_DIR) && !entry.isDirectory()) {
                    File outputFile = new File(outputDir, entry.getName());
                    outputFile.getParentFile().mkdirs();

                    try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                        byte[] buffer = new byte[1024];
                        int len;
                        while ((len = zis.read(buffer)) > 0) {
                            fos.write(buffer, 0, len);
                        }
                    }
                }
                zis.closeEntry();
            }
        }
    }
}
