package dev.healthlog.android.testing.guards

import java.io.File
import java.util.zip.ZipFile

/** Every class below [packageName] on the test's class path, whichever module it comes from. */
fun compiledClasses(packageName: String): List<Class<*>> {
    val folder = packageName.replace('.', '/') + "/"
    val loader = object {}.javaClass.classLoader
    return System.getProperty("java.class.path").orEmpty().split(File.pathSeparator).map(::File).filter(File::exists)
        .flatMap { root ->
            if (root.isDirectory) {
                root.walk().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.toList()
            } else if (root.extension == "jar") {
                ZipFile(root).use { zip -> zip.entries().asSequence().map { it.name }.toList() }
            } else {
                emptyList()
            }
        }
        .filter { it.startsWith(folder) && it.endsWith(".class") }
        .distinct().sorted()
        .map { Class.forName(it.removeSuffix(".class").replace('/', '.'), false, loader) }
}
