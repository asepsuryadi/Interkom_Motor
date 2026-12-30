/*
 * MODUL: ConnectionWatch.kt   LOKASI: core/
 * APA INI: mendeteksi rider yang baru terputus atau tersambung, untuk nada peringatan dan log.
 */
package id.asep.interkom.core

class Change(val gained: List<Rider>, val lost: List<Rider>)

class ConnectionWatch {
    private var connected = emptyMap<Int, Rider>()

    fun update(riders: List<Rider>): Change {
        val now = riders.filter { it.lostSeconds == 0 }.associateBy { it.id }
        val gained = now.filterKeys { it !in connected }.values.toList()
        // A rider who restarts comes back under a new id; the old one is not a loss.
        val names = now.values.map { it.name }.toSet()
        val lost = connected.filter { (id, r) -> id !in now && r.name !in names }.values.toList()
        connected = now
        return Change(gained, lost)
    }
}
