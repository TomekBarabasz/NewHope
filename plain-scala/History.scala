package newhope.workshop

object MyHistory {
   def apply[T](input: T, length: Int, init: T = null): Seq[T] = {
      Array.fill(length)(T)
   }
}

object WorkshopTest extends App {
   println("Hello, World!")
}
