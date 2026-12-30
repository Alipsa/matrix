package external

import se.alipsa.groovy.datautil.DataBaseProvider

/**
 * Metadata for one opt-in real database server/driver profile: pinned container image and JDBC driver
 * versions, driver class, default local-only container credentials, CPU architectures of the image,
 * binary column DDL type, schema-discovery capabilities, and licensing notes.
 */
class SqlExternalProfile {

  static final String POSTGRESQL = 'postgresql'
  static final String MYSQL = 'mysql'
  static final String MARIADB = 'mariadb'
  static final String SQLSERVER = 'sqlserver'
  static final String ORACLE = 'oracle'
  static final String DB2 = 'db2'

  static final String AMD64 = 'linux/amd64'
  static final String ARM64 = 'linux/arm64'
  private static final String X86_32 = 'linux/386'
  private static final String ARM_V5 = 'linux/arm/v5'
  private static final String ARM_V7 = 'linux/arm/v7'
  private static final String PPC64LE = 'linux/ppc64le'
  private static final String RISCV64 = 'linux/riscv64'
  private static final String S390X = 'linux/s390x'

  private static final String BINARY_VARBINARY = 'varbinary(255)'
  private static final String DB_MATRIX = 'matrixdb'
  private static final String USER_MATRIX = 'matrixuser'
  private static final int PORT_MYSQL_MARIADB = 3306
  private static final int TIMEOUT_DEFAULT = 120
  private static final int PROBE_TIMEOUT_DEFAULT = 60
  private static final int PROBE_TIMEOUT_LONG = 120

  /** Supported profile ids in canonical order (also validated by the Gradle externalTest task). */
  static final List<String> SUPPORTED_IDS = Collections.unmodifiableList(
      [POSTGRESQL, MYSQL, MARIADB, SQLSERVER, ORACLE, DB2])

  private static final Map<String, SqlExternalProfile> PROFILES = buildProfiles()

  final String id
  final DataBaseProvider provider
  final String image
  final String driverVersion
  final String driverClassName
  final int port
  final String defaultUser
  final String defaultPassword
  final String adminPassword
  final String defaultDatabase
  final String binaryColumnType
  final List<String> cpuArchitectures
  final boolean schemaDiscovery
  final boolean underscoreSchemaRegression
  final int startupTimeoutSeconds
  final int jdbcProbeTimeoutSeconds
  final String licenseNote

  /**
   * Builds a profile descriptor from a metadata map (private construction via {@link #forId}).
   */
  private SqlExternalProfile(Map<String, Object> values) {
    id = values.id as String
    provider = values.provider as DataBaseProvider
    image = values.image as String
    String catalogProp = "matrix.sql.external.${id}.driverVersion"
    String fromCatalog = System.getProperty(catalogProp)
    driverVersion = fromCatalog != null && !fromCatalog.isBlank() ? fromCatalog : (values.driverVersion as String)
    driverClassName = values.driverClassName as String
    port = values.port as int
    defaultUser = values.defaultUser as String
    defaultPassword = values.defaultPassword as String
    adminPassword = values.adminPassword as String
    defaultDatabase = values.defaultDatabase as String
    binaryColumnType = values.binaryColumnType as String
    cpuArchitectures = Collections.unmodifiableList(new ArrayList<>(values.cpuArchitectures as List<String>))
    schemaDiscovery = values.schemaDiscovery as boolean
    underscoreSchemaRegression = values.underscoreSchemaRegression as boolean
    startupTimeoutSeconds = values.startupTimeoutSeconds as int
    jdbcProbeTimeoutSeconds = values.jdbcProbeTimeoutSeconds as int
    licenseNote = values.licenseNote as String
  }

  /**
   * Returns the profile descriptor for a canonical profile id.
   *
   * @param id canonical profile id (lowercase, e.g. {@code postgresql})
   * @return the immutable profile descriptor
   * @throws IllegalArgumentException if the id is not a supported profile
   */
  static SqlExternalProfile forId(String id) {
    SqlExternalProfile profile = id != null ? PROFILES.get(id) : null
    if (profile == null) {
      throw new IllegalArgumentException(
          "Unknown external SQL profile '$id'. Supported profiles: ${SUPPORTED_IDS.join(', ')}")
    }
    profile
  }

  /**
   * Returns all supported profile descriptors keyed by canonical profile id in canonical order.
   *
   * @return unmodifiable map of profile id to profile descriptor
   */
  static Map<String, SqlExternalProfile> allProfiles() {
    Collections.unmodifiableMap(PROFILES)
  }

  private static Map<String, SqlExternalProfile> buildProfiles() {
    Map<String, SqlExternalProfile> map = [:]
    add(map, new SqlExternalProfile([
        id: POSTGRESQL, provider: DataBaseProvider.POSTGRESQL, image: 'postgres:17.7',
        driverVersion: '42.7.15', driverClassName: 'org.postgresql.Driver', port: 5432,
        defaultUser: USER_MATRIX, defaultPassword: 'MatrixPg2026Pass', defaultDatabase: DB_MATRIX,
        binaryColumnType: 'bytea', cpuArchitectures: [AMD64, ARM64, X86_32, ARM_V5, ARM_V7, PPC64LE, RISCV64, S390X],
        schemaDiscovery: true, underscoreSchemaRegression: true,
        startupTimeoutSeconds: TIMEOUT_DEFAULT, jdbcProbeTimeoutSeconds: PROBE_TIMEOUT_DEFAULT,
        licenseNote: null
    ]))
    add(map, new SqlExternalProfile([
        id: MYSQL, provider: DataBaseProvider.MYSQL, image: 'mysql:8.4.7',
        driverVersion: '8.4.0', driverClassName: 'com.mysql.cj.jdbc.Driver', port: PORT_MYSQL_MARIADB,
        defaultUser: USER_MATRIX, defaultPassword: 'MatrixMy2026Pass', defaultDatabase: DB_MATRIX,
        binaryColumnType: BINARY_VARBINARY, cpuArchitectures: [AMD64, ARM64],
        schemaDiscovery: true, underscoreSchemaRegression: false,
        startupTimeoutSeconds: TIMEOUT_DEFAULT, jdbcProbeTimeoutSeconds: PROBE_TIMEOUT_DEFAULT,
        licenseNote: null
    ]))
    add(map, new SqlExternalProfile([
        id: MARIADB, provider: DataBaseProvider.MARIADB, image: 'mariadb:11.4.9',
        driverVersion: '3.5.11', driverClassName: 'org.mariadb.jdbc.Driver', port: PORT_MYSQL_MARIADB,
        defaultUser: USER_MATRIX, defaultPassword: 'MatrixMar2026Pass', defaultDatabase: DB_MATRIX,
        binaryColumnType: BINARY_VARBINARY, cpuArchitectures: [AMD64, ARM64, PPC64LE, S390X],
        schemaDiscovery: true, underscoreSchemaRegression: false,
        startupTimeoutSeconds: TIMEOUT_DEFAULT, jdbcProbeTimeoutSeconds: PROBE_TIMEOUT_DEFAULT,
        licenseNote: null
    ]))
    add(map, new SqlExternalProfile([
        id: SQLSERVER, provider: DataBaseProvider.MSSQL,
        image: 'mcr.microsoft.com/mssql/server:2022-CU21-ubuntu-22.04',
        driverVersion: '13.6.3.jre11', driverClassName: 'com.microsoft.sqlserver.jdbc.SQLServerDriver',
        port: 1433, defaultUser: 'sa', defaultPassword: 'SqlServer2026aPass', defaultDatabase: 'master',
        binaryColumnType: BINARY_VARBINARY, cpuArchitectures: [AMD64],
        schemaDiscovery: true, underscoreSchemaRegression: false,
        startupTimeoutSeconds: 180, jdbcProbeTimeoutSeconds: PROBE_TIMEOUT_DEFAULT,
        licenseNote: 'Microsoft SQL Server container EULA accepted via ACCEPT_EULA=Y'
    ]))
    add(map, new SqlExternalProfile([
        id: ORACLE, provider: DataBaseProvider.ORACLE, image: 'gvenzl/oracle-free:23.26.0-slim-faststart',
        driverVersion: '23.26.0.0.0', driverClassName: 'oracle.jdbc.OracleDriver', port: 1521,
        defaultUser: USER_MATRIX, defaultPassword: 'OracleApp2026Pass', adminPassword: 'OracleAdmin2026a',
        defaultDatabase: 'FREEPDB1', binaryColumnType: 'raw(255)',
        cpuArchitectures: [AMD64, ARM64],
        schemaDiscovery: true, underscoreSchemaRegression: false,
        startupTimeoutSeconds: 300, jdbcProbeTimeoutSeconds: PROBE_TIMEOUT_LONG,
        licenseNote: 'Oracle Free container terms (gvenzl/oracle-free; Oracle Free Use Terms and Conditions)'
    ]))
    add(map, new SqlExternalProfile([
        id: DB2, provider: DataBaseProvider.DB2, image: 'icr.io/db2_community/db2:11.5.9.0',
        driverVersion: '11.5.9.0', driverClassName: 'com.ibm.db2.jcc.DB2Driver', port: 50000,
        defaultUser: 'db2inst1', defaultPassword: 'Db2Inst2026aPass', defaultDatabase: 'testdb',
        binaryColumnType: BINARY_VARBINARY, cpuArchitectures: [AMD64, PPC64LE, S390X],
        schemaDiscovery: true, underscoreSchemaRegression: false,
        startupTimeoutSeconds: 600, jdbcProbeTimeoutSeconds: PROBE_TIMEOUT_LONG,
        licenseNote: 'IBM Db2 Community license accepted via LICENSE=accept'
    ]))
    map
  }

  private static void add(Map<String, SqlExternalProfile> map, SqlExternalProfile profile) {
    map.put(profile.id, profile)
  }

  @Override
  String toString() {
    "SqlExternalProfile(id='$id', image='$image', driverVersion='$driverVersion')"
  }
}
