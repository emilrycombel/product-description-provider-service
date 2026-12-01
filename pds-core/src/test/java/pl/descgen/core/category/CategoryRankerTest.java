package pl.descgen.core.category;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class CategoryRankerTest {

    /** Real Allegro paths, including the generic siblings that used to crowd out the right leaf. */
    private static final List<Category> LEAVES = List.of(
            leaf("10532", "Elektronika > Telefony i Akcesoria > Akcesoria GSM > Folie i szkła ochronne"),
            leaf("324027", "Elektronika > Komputery > Tablety > Akcesoria > Folie i szkła ochronne"),
            leaf("261195", "Elektronika > Telefony i Akcesoria > Smartwatche i akcesoria > Folie i szkła ochronne"),
            leaf("257349", "Elektronika > Fotografia > Akcesoria > Filtry > Ochronne"),
            leaf("323876", "Elektronika > Telefony i Akcesoria > Smartfony i telefony komórkowe > Apple > iPhone 16"),
            leaf("353", "Elektronika > Telefony i Akcesoria > Akcesoria GSM > Etui i pokrowce"),
            leaf("324026", "Elektronika > Komputery > Tablety > Akcesoria > Etui"),
            leaf("20164", "Elektronika > RTV i AGD > Sprzęt car audio > Panele i etui > Etui"),
            leaf("4793", "Elektronika > Telefony i Akcesoria > Akcesoria GSM > Kable > Pojedyncze kable"),
            leaf("302186", "Kultura i rozrywka > Bilety > Widowiska > Kabarety"),
            leaf("19357", "Elektronika > Telefony i Akcesoria > Akcesoria GSM > Ładowarki > Sieciowe"),
            leaf("76370", "Elektronika > RTV i AGD > Zasilanie > Ładowarki"),
            leaf("50702", "Dziecko > Artykuły szkolne > Przybory do pisania > Akcesoria > Temperówki"));

    private static Category leaf(String id, String path) {
        String name = path.substring(path.lastIndexOf('>') + 1).strip();
        return new Category(CategoryId.of(id), null, name, path, true, false);
    }

    private static String top(String keywords, String context) {
        return CategoryRanker.rank(keywords, context, LEAVES, 25).get(0).id().value();
    }

    @Test
    void picksTheBranchTheKeywordsDescribe() {
        assertThat(top("szkło hartowane szkło ochronne na telefon folia ochronna na ekran",
                "tempered glass screen protector Szkło 9H iPhone 16")).isEqualTo("10532");
        assertThat(top("szkło hartowane na tablet folia na tablet", "tempered glass iPad")).isEqualTo("324027");
        assertThat(top("etui na telefon pokrowiec na telefon etui silikonowe", "phone case Galaxy S24"))
                .isEqualTo("353");
        assertThat(top("ładowarka do telefonu ładowarka sieciowa", "wall charger 20W")).isEqualTo("19357");
        assertThat(top("kabel do telefonu kabel usb-c", "cable")).isEqualTo("4793");
    }

    @Test
    void contextAloneNeverOutweighsKeywordsAndUnrelatedTextFindsNothing() {
        List<Category> ranked = CategoryRanker.rank("szkło ochronne na telefon", "tempered glass", LEAVES, 25);
        assertThat(ranked).extracting(c -> c.id().value()).doesNotContain("302186")
                .first().isEqualTo("10532");
        assertThat(ranked.indexOf(LEAVES.get(12))).isGreaterThan(ranked.indexOf(LEAVES.get(0)));
        assertThat(CategoryRanker.rank("zzz qqq", "xyz", LEAVES, 25)).isEmpty();
        assertThat(CategoryRanker.rank("", "", LEAVES, 25)).isEmpty();
        assertThat(CategoryRanker.rank("etui", "", LEAVES, 2)).hasSize(2);
        List<Category> shortName = List.of(leaf("1", "Elektronika > RTV i AGD > TV"));
        assertThat(CategoryRanker.rank("", "rtv", shortName, 5)).hasSize(1);
    }

    @Test
    void wordFormsMatchAcrossPolishInflectionOnly() {
        assertThat(CategoryRanker.sameWord("kabel", "kable")).isTrue();
        assertThat(CategoryRanker.sameWord("szkło", "szkła")).isTrue();
        assertThat(CategoryRanker.sameWord("telefon", "telefonów")).isTrue();
        assertThat(CategoryRanker.sameWord("telefonu", "telefony")).isTrue();
        assertThat(CategoryRanker.sameWord("przewód", "przewody")).isTrue();
        assertThat(CategoryRanker.sameWord("pokrowiec", "pokrowce")).isTrue();
        assertThat(CategoryRanker.sameWord("etui", "etui")).isTrue();

        assertThat(CategoryRanker.sameWord("kabel", "kabarety")).isFalse();
        assertThat(CategoryRanker.sameWord("kabel", "kabury")).isFalse();
        assertThat(CategoryRanker.sameWord("przewód", "proza")).isFalse();
        assertThat(CategoryRanker.sameWord("lampa", "lamy")).isFalse();
        assertThat(CategoryRanker.sameWord("etui", "kabel")).isFalse();
        assertThat(CategoryRanker.sameWord("kabarety", "kabel")).isFalse();
        assertThat(CategoryRanker.sameWord("etui", "etap")).isFalse();
    }

    @Test
    void wordsAreLowerCasedWithoutStopWordsOrShortTokens() {
        assertThat(CategoryRanker.words("Ładowarka DO telefonu, USB-C 20W i kabel"))
                .containsExactly("ładowarka", "telefonu", "usb", "kabel");
    }
}
