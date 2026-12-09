package com.shopstream.discovery;

import com.shopstream.discovery.adapter.SimilarItems;
import com.shopstream.discovery.application.*;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RelatedContractTest {
    static Stream<RelatedItemsProvider> providers() {
        return Stream.of(new SimilarItems(), new RelatedItemsProvider() {
            public String type() { return "BY_NAME"; }
            public List<Related.Item> recommend(Catalog.Product source, List<Catalog.Product> candidates) {
                return candidates.stream().filter(p -> p.published() && !p.id().equals(source.id()))
                        .sorted(Comparator.comparing(Catalog.Product::name)).limit(6)
                        .map(p -> new Related.Item(p.id(),p.name(),p.price(),p.category(),p.stockLevel(),"Alphabetical category picks")).toList();
            }
        });
    }
    @ParameterizedTest @MethodSource("providers")
    void strategiesCanBeRegisteredWithoutChangingUseCase(RelatedItemsProvider provider) {
        var catalog = mock(Catalog.class);
        var source = DiscoveryTest.product("source","HOME","Pot",3);
        var peer = DiscoveryTest.product("peer","HOME","Pan",4);
        when(catalog.byId(source.id())).thenReturn(Optional.of(source));
        when(catalog.list("HOME")).thenReturn(List.of(source,peer));
        var response = new Related(catalog,List.of(provider)).execute(source.id(),provider.type());
        assertThat(response.type()).isEqualTo(provider.type());
        assertThat(response.results()).singleElement().satisfies(r -> {
            assertThat(r.productId()).isEqualTo(peer.id());
            assertThat(r.price()).isEqualTo(peer.price());
            assertThat(r.stockLevel()).isEqualTo(peer.stockLevel());
            assertThat(r.reason()).isNotBlank();
        });
    }
}
