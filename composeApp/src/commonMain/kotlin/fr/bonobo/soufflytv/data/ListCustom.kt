package fr.bonobo.soufflytv.data

import fr.bonobo.soufflytv.model.Category
import fr.bonobo.soufflytv.model.Channel
import fr.bonobo.soufflytv.model.Section
import kotlinx.serialization.Serializable

/*
 * Personnalisation des listes d'un compte : chaînes renommées, renumérotées, masquées,
 * ordre choisi dans chaque catégorie (et dans les favoris), catégories renommées et réordonnées.
 * Tout est rangé par identifiant : la personnalisation survit à la mise à jour de la liste du fournisseur.
 */

@Serializable
data class SourceCustom(
    /** Chaînes renommées : identifiant → nom choisi. */
    val names: Map<String, String> = emptyMap(),
    /** Numéros choisis : identifiant → numéro (zapping par numéro compris). */
    val numbers: Map<String, Int> = emptyMap(),
    /** Chaînes masquées : identifiant → nom (pour les réafficher depuis les réglages). */
    val hidden: Map<String, String> = emptyMap(),
    /**
     * Ordre choisi : « RUBRIQUE|categorie » → identifiants des chaînes dans l'ordre ;
     * « RUBRIQUE » → identifiants des catégories dans l'ordre.
     */
    val order: Map<String, List<String>> = emptyMap(),
    /** Catégories renommées : « RUBRIQUE|categorie » → nom choisi. */
    val categoryNames: Map<String, String> = emptyMap(),
) {
    val isEmpty: Boolean
        get() = names.isEmpty() && numbers.isEmpty() && hidden.isEmpty() && order.isEmpty() && categoryNames.isEmpty()

    /** Restauration : ce qui existe déjà l'emporte, [other] complète. */
    fun mergedWith(other: SourceCustom) = SourceCustom(
        names = other.names + names,
        numbers = other.numbers + numbers,
        hidden = other.hidden + hidden,
        order = other.order + order,
        categoryNames = other.categoryNames + categoryNames,
    )
}

/** Clé de l'ordre des chaînes d'une catégorie (Favoris et « Toutes » compris). */
fun channelOrderKey(section: Section, categoryId: String) = "${section.name}|$categoryId"

/** Clé de l'ordre des catégories d'une rubrique. */
fun categoryOrderKey(section: Section) = section.name

/** Clé du nom choisi pour une catégorie. */
fun categoryNameKey(section: Section, categoryId: String) = "${section.name}|$categoryId"

/**
 * Liste dans l'ordre choisi : les éléments rangés d'abord, dans l'ordre enregistré ;
 * les autres (nouveautés du fournisseur) ensuite, dans leur ordre d'origine.
 */
fun <T> applyOrder(list: List<T>, order: List<String>?, id: (T) -> String): List<T> {
    if (order.isNullOrEmpty() || list.size < 2) return list
    val rank = HashMap<String, Int>(order.size * 2)
    order.forEachIndexed { i, key -> if (key !in rank) rank[key] = i }
    return list.withIndex()
        .sortedWith(compareBy<IndexedValue<T>>({ rank[id(it.value)] ?: Int.MAX_VALUE }, { it.index }))
        .map { it.value }
}

/** Chaînes masquées retirées, noms et numéros choisis appliqués, puis l'ordre enregistré sous [orderKey]. */
fun SourceCustom.applyTo(list: List<Channel>, orderKey: String?): List<Channel> {
    if (isEmpty || list.isEmpty()) return list
    val visible = if (hidden.isEmpty()) list else list.filter { it.id !in hidden }
    val renamed = if (names.isEmpty() && numbers.isEmpty()) {
        visible
    } else {
        visible.map { ch ->
            val name = names[ch.id]
            val number = numbers[ch.id]
            if (name == null && number == null) ch else ch.copy(name = name ?: ch.name, number = number ?: ch.number)
        }
    }
    return applyOrder(renamed, orderKey?.let { order[it] }) { it.id }
}

/** Catégories d'une rubrique avec les noms et l'ordre choisis. */
fun SourceCustom.applyToCategories(section: Section, list: List<Category>): List<Category> {
    if (isEmpty || list.isEmpty()) return list
    val named = if (categoryNames.isEmpty()) {
        list
    } else {
        list.map { c -> categoryNames[categoryNameKey(section, c.id)]?.let { c.copy(name = it) } ?: c }
    }
    return applyOrder(named, order[categoryOrderKey(section)]) { it.id }
}

/** Copie de la liste où l'élément [from] a pris la place [to]. */
fun <T> List<T>.moved(from: Int, to: Int): List<T> {
    if (from !in indices || to !in indices || from == to) return this
    val copy = toMutableList()
    val item = copy.removeAt(from)
    copy.add(to, item)
    return copy
}
