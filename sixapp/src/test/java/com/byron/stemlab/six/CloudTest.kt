package com.byron.stemlab.six
import org.junit.Test
import org.junit.Assert.*
import java.io.File
class CloudTest {
 @Test fun privateHttpsOnly(){
  val host="https://node.example.ts.net:19443"
  assertEquals(host,Cloud.base(" $host/healthz "))
  for(bad in listOf("http://node.example.ts.net", "$host/evil", "$host@evil.com", "https://example.org", "$host?x=1")) assertTrue(runCatching{Cloud.base(bad)}.isFailure)
  assertTrue(Cloud.job.matches("/jobs/"+"a".repeat(32)))
  assertFalse(Cloud.job.matches("/jobs/../etc"))
 }
 @Test fun rejectTruncatedAndWrongHeaders(){
  val tmp=File.createTempFile("six","wav")
  try {
   val h=ByteArray(44){it.toByte()};tmp.writeBytes(h+ByteArray(8))
   assertTrue(Cloud.matches(tmp,h,52L));assertFalse(Cloud.matches(tmp,h,60L))
   assertFalse(Cloud.matches(tmp,ByteArray(44),52L))
  } finally {tmp.delete()}
 }
}
