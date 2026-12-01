package io.github.bcarter97.http4sgrpc.reflection

import cats.syntax.all.*
import com.google.protobuf.ByteString
import scalapb.GeneratedFileObject
import scalapb.descriptors.{Descriptor, FileDescriptor}

import scala.collection.immutable.ListMap

/** Lookup tables for answering reflection requests, built once from the generated file objects.
  *
  * @param services
  *   fully-qualified names of every service
  * @param files
  *   file name to the serialised descriptors of that file followed by its transitive dependencies
  * @param symbols
  *   fully-qualified symbol to the name of the file declaring it
  *
  * @see
  *   https://github.com/grpc/grpc-java/blob/master/services/src/main/java/io/grpc/protobuf/services/ProtoReflectionServiceV1.java
  */
final case class ReflectionIndex(
    services: List[String],
    files: Map[String, List[ByteString]],
    symbols: Map[String, String]
) {

  def fileByName(name: String): Option[List[ByteString]] =
    files.get(name)

  def fileContainingSymbol(symbol: String): Option[List[ByteString]] =
    symbols.get(symbol).flatMap(files.get)

}

object ReflectionIndex {

  def apply(roots: List[GeneratedFileObject]): ReflectionIndex = {
    val all = closure(roots)

    ReflectionIndex(
      services = all.flatMap(_.scalaDescriptor.services).map(_.fullName),
      files = all.map(file => name(file) -> closure(List(file)).map(_.javaDescriptor.toProto.toByteString)).toMap,
      symbols = all.flatMap(file => symbols(file.scalaDescriptor).tupleRight(name(file))).toMap
    )
  }

  /** Every file reachable from `roots`, each once, with a file always preceding its dependencies. */
  private def closure(roots: List[GeneratedFileObject]): List[GeneratedFileObject] = {
    def visit(
        seen: ListMap[String, GeneratedFileObject],
        file: GeneratedFileObject
    ): ListMap[String, GeneratedFileObject] =
      if (seen.contains(name(file))) seen
      else file.dependencies.foldLeft(seen.updated(name(file), file))(visit)

    roots.foldLeft(ListMap.empty)(visit).values.toList
  }

  private def name(file: GeneratedFileObject): String =
    file.scalaDescriptor.fullName

  private def symbols(file: FileDescriptor): List[String] = {
    val services = file.services.flatMap(service => service.fullName +: service.methods.map(_.fullName))
    val messages = file.messages.flatMap(messageSymbols)
    val enums    = file.enums.map(_.fullName)
    (services ++ messages ++ enums).toList
  }

  private def messageSymbols(message: Descriptor): Vector[String] =
    message.fullName +: (message.nestedMessages.flatMap(messageSymbols) ++ message.enums.map(_.fullName))

}
