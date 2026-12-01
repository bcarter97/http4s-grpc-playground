package io.github.bcarter97.http4sgrpc.reflection

import cats.syntax.all.*
import com.google.protobuf.ByteString
import com.google.protobuf.Descriptors.{Descriptor, FieldDescriptor, FileDescriptor}
import scalapb.GeneratedFileObject

import scala.jdk.CollectionConverters.*

/** @see
  *   https://github.com/grpc/grpc-java/blob/master/services/src/main/java/io/grpc/protobuf/services/ProtoReflectionServiceV1.java
  */
final case class ReflectionIndex(
    services: List[String],
    files: Map[String, FileDescriptor],
    symbols: Map[String, FileDescriptor],
    extensions: Map[String, Map[Int, FileDescriptor]]
) {

  def fileByName(name: String): Option[List[ByteString]] =
    files.get(name).map(ReflectionIndex.withDependencies)

  def fileContainingSymbol(symbol: String): Option[List[ByteString]] =
    symbols.get(symbol).map(ReflectionIndex.withDependencies)

  def fileContainingExtension(containingType: String, number: Int): Option[List[ByteString]] =
    extensions.get(containingType).flatMap(_.get(number)).map(ReflectionIndex.withDependencies)

  def extensionNumbers(containingType: String): Option[List[Int]] =
    extensions.get(containingType).map(_.keys.toList.sorted)

}

object ReflectionIndex {

  def apply(roots: List[GeneratedFileObject]): Either[Throwable, ReflectionIndex] =
    Either.catchNonFatal(roots.map(_.javaDescriptor)).flatMap(fromDescriptors)

  private def fromDescriptors(roots: List[FileDescriptor]): Either[Throwable, ReflectionIndex] = {
    val all        = closure(roots)
    val symbols    = all.flatMap(file => symbolNames(file).tupleRight(file))
    val extensions = all.flatMap(file => extensionKeys(file).tupleRight(file))

    val duplicates =
      duplicated(all.fproductLeft(_.getName)) ++
        duplicated(symbols) ++
        duplicated(extensions.map { case ((tpe, number), file) => s"$tpe($number)" -> file })

    Either.cond(
      duplicates.isEmpty,
      ReflectionIndex(
        services = roots.distinct.flatMap(_.getServices.asScala).map(_.getFullName),
        files = all.fproductLeft(_.getName).toMap,
        symbols = symbols.toMap,
        extensions = extensions.groupMapReduce(_._1._1) { case ((_, number), file) => Map(number -> file) }(_ ++ _)
      ),
      IllegalStateException(s"Duplicate definitions: ${duplicates.mkString(", ")}")
    )
  }

  private def withDependencies(file: FileDescriptor): List[ByteString] =
    closure(List(file)).map(_.toProto.toByteString)

  private def closure(roots: List[FileDescriptor]): List[FileDescriptor] = {
    def visit(seen: Vector[FileDescriptor], file: FileDescriptor): Vector[FileDescriptor] =
      if (seen.contains(file)) seen
      else file.getDependencies.asScala.foldLeft(seen :+ file)(visit)

    roots.foldLeft(Vector.empty)(visit).toList
  }

  private def duplicated(entries: List[(String, FileDescriptor)]): List[String] =
    entries.groupMap(_._1)(_._2).collect { case (key, files) if files.sizeIs > 1 => key }.toList.sorted

  private def symbolNames(file: FileDescriptor): List[String] = {
    val services = file.getServices.asScala.toList.flatMap(service =>
      service.getFullName :: service.getMethods.asScala.toList.map(_.getFullName)
    )
    val messages = file.getMessageTypes.asScala.toList.flatMap(messageSymbols)
    val enums    = file.getEnumTypes.asScala.toList.map(_.getFullName)
    services ++ messages ++ enums
  }

  private def messageSymbols(message: Descriptor): List[String] =
    message.getFullName ::
      (message.getNestedTypes.asScala.toList.flatMap(messageSymbols) ++
        message.getEnumTypes.asScala.toList.map(_.getFullName))

  private def extensionKeys(file: FileDescriptor): List[(String, Int)] =
    (file.getExtensions.asScala.toList ++ file.getMessageTypes.asScala.toList.flatMap(messageExtensions))
      .map(extension => extension.getContainingType.getFullName -> extension.getNumber)

  private def messageExtensions(message: Descriptor): List[FieldDescriptor] =
    message.getExtensions.asScala.toList ++ message.getNestedTypes.asScala.toList.flatMap(messageExtensions)

}
