def secretsManagerService = spring.getBean("secretsManagerService")
def key = secretsManagerService.getAppSyncApiKey()
println "###BEGIN_TREX_KEY###"
println(key == null ? "" : key.toString().trim())
println "###END_TREX_KEY###"
