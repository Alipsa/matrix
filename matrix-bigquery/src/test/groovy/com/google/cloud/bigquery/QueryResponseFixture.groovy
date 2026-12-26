package com.google.cloud.bigquery

import groovy.transform.CompileStatic

import com.google.common.collect.ImmutableList

/** Builds actual SDK responses to verify compatibility with the SDK's non-public accessors. */
@CompileStatic
class QueryResponseFixture {

  /**
   * Builds a concrete SDK response without mocking its metadata accessors.
   *
   * @param completed whether the query is complete
   * @param totalRows total result-row count
   * @param errors query errors (default empty)
   * @return the SDK's concrete query response
   */
  static QueryResponse create(boolean completed, long totalRows, List<BigQueryError> errors = []) {
    QueryResponse.newBuilder()
        .setSchema(Schema.of(Field.of('value', StandardSQLTypeName.INT64)))
        .setCompleted(completed)
        .setTotalRows(totalRows)
        .setErrors(ImmutableList.copyOf(errors))
        .build()
  }
}
