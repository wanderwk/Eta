package io.github.mangi.eta.agent.overlay

import android.graphics.Rect
import io.github.mangi.eta.agent.accessibility.AgentAccessibilityService
import kotlin.math.abs

/**
 * Extrai o texto visível da tela a partir da árvore de acessibilidade, em ordem
 * de leitura (linhas de cima para baixo, itens da esquerda para a direita).
 *
 * Limitação conhecida: o coletor existente trunca o texto e a descrição de cada
 * nó em 120 caracteres, então textos longos de um único nó vêm cortados. Isso é
 * aceito aqui de propósito (é o mesmo dado que o agente enxerga) e não deve ser
 * contornado neste extrator.
 *
 * [extractText] faz consulta à árvore de acessibilidade: chame fora da thread
 * principal (ex.: Dispatchers.Default).
 */
internal object EtaScreenTextExtractor {

    private const val MAX_NODES = 600
    private const val MAX_TOTAL_CHARS = 20_000

    /** Tolerância mínima, em px, para considerar dois nós na mesma linha. */
    private const val MIN_LINE_TOLERANCE_PX = 24

    fun isAccessibilityAvailable(): Boolean = AgentAccessibilityService.current() != null

    /**
     * Retorna o texto da tela inteira ou, se [selection] não for nula, apenas dos
     * nós cujos limites intersectam a seleção (coordenadas de tela, em px).
     * Nós de senha são sempre ignorados; nós do pacote [ownPackage] (o próprio
     * Eta) também, para a bolha/painel não entrarem no texto copiado.
     * Retorna "" se o serviço de acessibilidade não estiver ativo.
     */
    fun extractText(selection: Rect?, ownPackage: String? = null): String {
        val service = AgentAccessibilityService.current() ?: return ""
        val entries = service.queryNodes(MAX_NODES)
            .asSequence()
            .filter { node -> !node.password }
            .filter { node -> ownPackage == null || node.packageName != ownPackage }
            .filter { node -> selection == null || Rect.intersects(node.bounds, selection) }
            .mapNotNull { node ->
                val text = node.text.trim().ifEmpty { node.desc.trim() }
                if (text.isEmpty()) {
                    null
                } else {
                    Entry(
                        text = text,
                        centerX = node.bounds.centerX(),
                        centerY = node.bounds.centerY(),
                        height = node.bounds.height(),
                        left = node.bounds.left,
                    )
                }
            }
            .toList()
        if (entries.isEmpty()) return ""

        val ordered = orderByReadingLines(entries)

        // Remove duplicados exatos mantendo a primeira ocorrência (o que também
        // cobre duplicados consecutivos, comuns entre nó pai e filho).
        val seen = HashSet<String>()
        val builder = StringBuilder()
        for (entry in ordered) {
            if (!seen.add(entry.text)) continue
            val extra = if (builder.isEmpty()) entry.text.length else entry.text.length + 1
            if (builder.length + extra > MAX_TOTAL_CHARS) break
            if (builder.isNotEmpty()) builder.append('\n')
            builder.append(entry.text)
        }
        return builder.toString()
    }

    /**
     * Agrupa os nós em linhas: centros Y próximos (tolerância de metade da
     * altura média dos nós, com mínimo de [MIN_LINE_TOLERANCE_PX]) formam uma
     * linha; linhas são ordenadas por Y e os itens de cada linha por X.
     */
    private fun orderByReadingLines(entries: List<Entry>): List<Entry> {
        val averageHeight = entries.sumOf { it.height.coerceAtLeast(0) } / entries.size
        val tolerance = maxOf(MIN_LINE_TOLERANCE_PX, averageHeight / 2)

        val lines = mutableListOf<MutableList<Entry>>()
        for (entry in entries.sortedBy { it.centerY }) {
            val currentLine = lines.lastOrNull()
            // Compara com o centro Y médio da linha para não "escorregar" a linha
            // quando os itens têm alturas muito diferentes.
            val lineCenterY = currentLine?.let { line -> line.sumOf { it.centerY } / line.size }
            if (currentLine == null || lineCenterY == null ||
                abs(entry.centerY - lineCenterY) > tolerance
            ) {
                lines += mutableListOf(entry)
            } else {
                currentLine += entry
            }
        }
        return lines.flatMap { line -> line.sortedWith(compareBy({ it.left }, { it.centerX })) }
    }

    private data class Entry(
        val text: String,
        val centerX: Int,
        val centerY: Int,
        val height: Int,
        val left: Int,
    )
}
