package com.shopstream.discovery;

import com.shopstream.discovery.adapter.SimilarItems;
import com.shopstream.discovery.application.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DiscoveryTest {
    final Catalog catalog = mock(Catalog.class);
    final SearchIndex index = mock(SearchIndex.class);
    final EmbeddingGateway gateway = mock(EmbeddingGateway.class);
    final Search search = new Search(catalog,index,gateway);
    static Catalog.Product product(String id,String category,String name, int stock) {
        return new Catalog.Product(id,"sku-"+id,name,"short","the description",category,
                new BigDecimal("19.75"),stock,List.of("tag"),stock == 0 ? "OUT_OF_STOCK" : "ACTIVE");
    }

    @Test void firstRequestCanFindLiveProductsBeforeEvenKeywordsAreBuilt() {
        when(catalog.list("")).thenReturn(List.of(product("1","HOME","Carafe",3)));
        var result = search.execute("a carafe",10);
        assertThat(result.searchMode()).isEqualTo(Search.Mode.KEYWORD_FALLBACK);
        assertThat(result.results()).extracting(Search.Result::productId).containsExactly("1");
        verifyNoInteractions(gateway);
    }
    @Test void outagesDoNotHideKeywordResultsOrInventUnavailablePrices() {
        var p = product("1","HOME","Carafe",3);
        when(catalog.list("")).thenReturn(List.of(p));
        when(gateway.model()).thenReturn("tag");
        when(index.active()).thenReturn(Optional.of(new SearchIndex.Version(Documents.from(List.of(p)).revision(),"tag","digest")));
        when(gateway.digest()).thenThrow(new EmbeddingGateway.Unavailable());
        when(index.keyword(any(),any(),anyInt())).thenThrow(new SearchIndex.Unavailable());
        assertThat(search.execute("carafe",1).results().get(0).stockLevel()).isEqualTo(3);
        when(catalog.list("")).thenThrow(new Catalog.Unavailable());
        assertThatThrownBy(() -> search.execute("carafe",1)).isInstanceOf(Catalog.Unavailable.class);
    }
    @Test void changingStockDoesNotInvalidateVectorsAndResponsesUseFreshStock() {
        var first = product("1","HOME","Carafe",3);
        var now = product("1","HOME","Carafe",0);
        var version = new SearchIndex.Version(Documents.from(List.of(first)).revision(),"tag","hash");
        var vector = new float[]{1,0};
        when(catalog.list("")).thenReturn(List.of(now));
        when(gateway.model()).thenReturn("tag"); when(gateway.digest()).thenReturn("hash");
        when(gateway.query("carafe")).thenReturn(vector);
        when(index.active()).thenReturn(Optional.of(version));
        when(index.nearest(version,vector,1)).thenReturn(List.of(new SearchIndex.Hit("1",0.9)));
        var response = search.execute("carafe",1);
        assertThat(response.searchMode()).isEqualTo(Search.Mode.SEMANTIC);
        assertThat(response.results().get(0).stockLevel()).isZero();
    }
    @Test void semanticSearchDropsWeakNeighborsAndKeepsTheThresholdBoundary() {
        var products = List.of(product("1","HOME","Oak Frame",3), product("2","HOME","Toy Car",3));
        var version = new SearchIndex.Version(Documents.from(products).revision(),"tag","digest");
        var vector = new float[]{1,0};
        when(catalog.list("")).thenReturn(products);
        when(gateway.model()).thenReturn("tag");
        when(gateway.digest()).thenReturn("digest");
        when(gateway.query("toy automobile")).thenReturn(vector);
        when(index.active()).thenReturn(Optional.of(version));
        when(index.nearest(version,vector,10)).thenReturn(List.of(
                new SearchIndex.Hit("1",0.64), new SearchIndex.Hit("2",0.6399)));

        var response = search.execute("toy automobile",10);

        assertThat(response.searchMode()).isEqualTo(Search.Mode.SEMANTIC);
        assertThat(response.results()).extracting(Search.Result::productId).containsExactly("1");
        verify(index,never()).keyword(any(),any(),anyInt());
    }
    @Test void explicitCategoryIntentFiltersBeforeApplyingTheRequestedLimit() {
        var apparel = product("1","APPAREL","Linen Shirt",3);
        var home = product("2","HOME","Pour-Over Set",3);
        var products = List.of(apparel,home);
        var version = new SearchIndex.Version(Documents.from(products).revision(),"tag","digest");
        var vector = new float[]{1,0};
        when(catalog.list("")).thenReturn(products);
        when(gateway.model()).thenReturn("tag");
        when(gateway.digest()).thenReturn("digest");
        when(gateway.query("some apparel for a party")).thenReturn(vector);
        when(index.active()).thenReturn(Optional.of(version));
        when(index.nearest(version,vector,2)).thenReturn(List.of(
                new SearchIndex.Hit(home.id(),0.90), new SearchIndex.Hit(apparel.id(),0.75)));

        var response = search.execute("some apparel for a party",1);

        assertThat(response.searchMode()).isEqualTo(Search.Mode.SEMANTIC);
        assertThat(response.results()).extracting(Search.Result::productId).containsExactly(apparel.id());
        verify(index).nearest(version,vector,2);
    }
    @Test void explicitDrinkIntentReturnsBeveragesInsteadOfDrinkware() {
        var drinkware = product("1","HOME","Ceramic Pour-Over Set",3);
        var beverage = product("2","BEVERAGES","Sparkling Mineral Water",3);
        var products = List.of(drinkware,beverage);
        var version = new SearchIndex.Version(Documents.from(products).revision(),"tag","digest");
        var vector = new float[]{1,0};
        when(catalog.list("")).thenReturn(products);
        when(gateway.model()).thenReturn("tag");
        when(gateway.digest()).thenReturn("digest");
        when(gateway.query("something to drink")).thenReturn(vector);
        when(index.active()).thenReturn(Optional.of(version));
        when(index.nearest(version,vector,2)).thenReturn(List.of(
                new SearchIndex.Hit(drinkware.id(),0.95), new SearchIndex.Hit(beverage.id(),0.72)));

        var response = search.execute("something to drink",1);

        assertThat(response.searchMode()).isEqualTo(Search.Mode.SEMANTIC);
        assertThat(response.results()).extracting(Search.Result::productId).containsExactly(beverage.id());
    }
    @Test void explicitPerfumeIntentReturnsFragranceProducts() {
        var other = product("1","HOME","Oak Frame",3);
        var perfume = product("2","BEAUTY","Amber and Cedar Eau de Parfum",3);
        var products = List.of(other,perfume);
        var version = new SearchIndex.Version(Documents.from(products).revision(),"tag","digest");
        var vector = new float[]{1,0};
        when(catalog.list("")).thenReturn(products);
        when(gateway.model()).thenReturn("tag");
        when(gateway.digest()).thenReturn("digest");
        when(gateway.query("perfume")).thenReturn(vector);
        when(index.active()).thenReturn(Optional.of(version));
        when(index.nearest(version,vector,2)).thenReturn(List.of(
                new SearchIndex.Hit(other.id(),0.90), new SearchIndex.Hit(perfume.id(),0.70)));

        var response = search.execute("perfume",1);

        assertThat(response.searchMode()).isEqualTo(Search.Mode.SEMANTIC);
        assertThat(response.results()).extracting(Search.Result::productId).containsExactly(perfume.id());
    }
    @Test void categoryIntentAlsoFiltersKeywordFallbackResults() {
        var drinkware = product("1","DRINKWARE","Insulated Travel Mug",3);
        var beverage = product("2","BEVERAGES","Sparkling Mineral Water",3);
        var products = List.of(drinkware,beverage);
        when(catalog.list("")).thenReturn(products);
        when(index.active()).thenReturn(Optional.empty());
        when(index.keyword(any(),any(),anyInt())).thenReturn(List.of(
                new SearchIndex.Hit(drinkware.id(),1.0), new SearchIndex.Hit(beverage.id(),0.5)));

        var beverageResponse = search.execute("something to drink",1);
        assertThat(beverageResponse.results()).extracting(Search.Result::productId).containsExactly(beverage.id());

        var response = search.execute("something to drink in",1);

        assertThat(response.searchMode()).isEqualTo(Search.Mode.KEYWORD_FALLBACK);
        assertThat(response.results()).extracting(Search.Result::productId).containsExactly(drinkware.id());
    }
    @Test void drinkInIntentReturnsDrinkwareInsteadOfBeverages() {
        var mug = product("1","DRINKWARE","Insulated Travel Mug",3);
        var beverage = product("2","BEVERAGES","Sparkling Mineral Water",3);
        var products = List.of(mug,beverage);
        var version = new SearchIndex.Version(Documents.from(products).revision(),"tag","digest");
        var vector = new float[]{1,0};
        when(catalog.list("")).thenReturn(products);
        when(gateway.model()).thenReturn("tag");
        when(gateway.digest()).thenReturn("digest");
        when(gateway.query("something to drink in")).thenReturn(vector);
        when(index.active()).thenReturn(Optional.of(version));
        when(index.nearest(version,vector,2)).thenReturn(List.of(
                new SearchIndex.Hit(beverage.id(),0.91), new SearchIndex.Hit(mug.id(),0.84)));

        var response = search.execute("something to drink in",1);

        assertThat(response.searchMode()).isEqualTo(Search.Mode.SEMANTIC);
        assertThat(response.results()).extracting(Search.Result::productId).containsExactly(mug.id());
    }
    @Test void unclassifiedSemanticSearchKeepsLexicalMatchesAndDropsWeakUnrelatedNeighbors() {
        var pourOver = product("1","HOME","Ceramic Pour-Over Set",3);
        var coffeeMug = product("2","DRINKWARE","Coffee Travel Mug",3);
        var perfume = product("3","BEAUTY","Rose Eau de Parfum",3);
        var products = List.of(pourOver,coffeeMug,perfume);
        var version = new SearchIndex.Version(Documents.from(products).revision(),"tag","digest");
        var vector = new float[]{1,0};
        when(catalog.list("")).thenReturn(products);
        when(gateway.model()).thenReturn("tag");
        when(gateway.digest()).thenReturn("digest");
        when(gateway.query("coffee")).thenReturn(vector);
        when(index.active()).thenReturn(Optional.of(version));
        when(index.nearest(version,vector,3)).thenReturn(List.of(
                new SearchIndex.Hit(pourOver.id(),0.684), new SearchIndex.Hit(coffeeMug.id(),0.640381),
                new SearchIndex.Hit(perfume.id(),0.640322)));

        var response = search.execute("coffee",3);

        assertThat(response.searchMode()).isEqualTo(Search.Mode.SEMANTIC);
        assertThat(response.results()).extracting(Search.Result::productId)
                .containsExactly(pourOver.id(),coffeeMug.id());
    }
    @Test void semanticSearchReturnsNoMatchesRatherThanWeakNeighbors() {
        var p = product("1","HOME","Oak Frame",3);
        var version = new SearchIndex.Version(Documents.from(List.of(p)).revision(),"tag","digest");
        var vector = new float[]{1,0};
        when(catalog.list("")).thenReturn(List.of(p));
        when(gateway.model()).thenReturn("tag");
        when(gateway.digest()).thenReturn("digest");
        when(gateway.query("toy automobile")).thenReturn(vector);
        when(index.active()).thenReturn(Optional.of(version));
        when(index.nearest(version,vector,10)).thenReturn(List.of(new SearchIndex.Hit("1",0.50)));

        var response = search.execute("toy automobile",10);

        assertThat(response.searchMode()).isEqualTo(Search.Mode.SEMANTIC);
        assertThat(response.results()).isEmpty();
        verify(index,never()).keyword(any(),any(),anyInt());
    }
    @Test void bothSourceProductsReceiveThreeDistinctExplainedPeersAndNoSelf() {
        var items = List.of(product("A","X","one",2), product("B","X","two",3),
                product("C","X","three",4),product("D","X","four",5));
        when(catalog.list("X")).thenReturn(items);
        for (var p : items.subList(0,2)) {
            when(catalog.byId(p.id())).thenReturn(Optional.of(p));
            var peers = new Related(catalog,List.of(new SimilarItems())).execute(p.id(),"SIMILAR").results();
            assertThat(peers).hasSize(3).extracting(Related.Item::productId).doesNotHaveDuplicates().doesNotContain(p.id());
            assertThat(peers).allMatch(r -> !r.reason().isBlank());
        }
    }
    @Test void rejectingMalformedBatchNeverPublishesVectors() {
        var writer = mock(IndexWriter.class);
        when(writer.tryExclusive(any())).thenAnswer(i -> { i.getArgument(0,Runnable.class).run(); return true; });
        when(catalog.list("")).thenReturn(List.of(product("1","x","a",1)));
        when(gateway.digest()).thenReturn("digest"); when(gateway.model()).thenReturn("tag");
        when(gateway.documents(anyList())).thenReturn(List.of(new float[]{Float.NaN}));
        assertThatThrownBy(() -> new RebuildIndex(catalog,gateway,index,writer).run()).isInstanceOf(EmbeddingGateway.Unavailable.class);
        verify(writer).publishKeywords(any()); verify(writer,never()).publishVectors(any(),anyList());
    }
}
