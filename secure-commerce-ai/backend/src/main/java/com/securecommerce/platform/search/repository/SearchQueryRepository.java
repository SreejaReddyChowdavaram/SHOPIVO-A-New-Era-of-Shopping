package com.securecommerce.platform.search.repository;

import com.securecommerce.platform.search.entity.SearchQuery;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SearchQueryRepository extends JpaRepository<SearchQuery, Long> {

    @Query("SELECT sq.normalizedQuery, COUNT(sq) as searchCount " +
           "FROM SearchQuery sq " +
           "GROUP BY sq.normalizedQuery " +
           "ORDER BY COUNT(sq) DESC")
    List<Object[]> findTopSearchQueries(Pageable pageable);

    @Query("SELECT sq.normalizedQuery, COUNT(sq) as searchCount " +
           "FROM SearchQuery sq " +
           "WHERE sq.resultCount = 0 " +
           "GROUP BY sq.normalizedQuery " +
           "ORDER BY COUNT(sq) DESC")
    List<Object[]> findTopZeroResultQueries(Pageable pageable);

    @Query("SELECT DISTINCT sq.normalizedQuery " +
           "FROM SearchQuery sq " +
           "WHERE LOWER(sq.normalizedQuery) LIKE LOWER(CONCAT(:prefix, '%')) " +
           "AND sq.resultCount > 0 " +
           "ORDER BY sq.normalizedQuery ASC")
    List<String> findMatchingSuggestions(@Param("prefix") String prefix, Pageable pageable);
}
